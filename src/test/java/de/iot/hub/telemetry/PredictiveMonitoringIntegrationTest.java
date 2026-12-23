package de.iot.hub.telemetry;

import de.iot.hub.telemetry.dto.AnomalyResponse;
import de.iot.hub.telemetry.dto.SensorHealthResponse;
import de.iot.hub.telemetry.dto.SensorHealthResponse.MetricHealth;
import de.iot.hub.telemetry.dto.SensorHealthResponse.ReasonCode;
import de.iot.hub.telemetry.dto.SensorHealthResponse.State;
import de.iot.hub.telemetry.dto.TelemetryRequest;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.MetricBaseline;
import de.iot.hub.telemetry.repository.MetricBaselineRepository;
import de.iot.hub.telemetry.service.FleetService;
import de.iot.hub.telemetry.service.TelemetryService;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

/** Learning, anomalies, forecasts and the live stream against a real PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class PredictiveMonitoringIntegrationTest {
    @Autowired private TelemetryService telemetry;
    @Autowired private FleetService fleet;
    @Autowired private MetricBaselineRepository baselines;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @LocalServerPort private int port;

    private final HttpClient http = HttpClient.newHttpClient();

    private static String newSensor() {
        return "INSIGHT-" + UUID.randomUUID();
    }

    private static TelemetryRequest reading(String sensor, double temperature) {
        var input = new TelemetryRequest();
        input.setEventId(UUID.randomUUID());
        input.setSensorId(sensor);
        input.setLocation("Test hall");
        input.setVoltage(230.0);
        input.setCurrent(5.0);
        input.setFrequency(50.0);
        input.setTemperature(temperature);
        input.setVibration(2.0);
        return input;
    }

    private void warmUp(String sensor) {
        for (int i = 0; i < 40; i++) {
            telemetry.processTelemetry(reading(sensor, 45 + (i % 3) * 0.5));
        }
    }

    private MetricBaseline temperatureBaseline(String sensor) {
        return baselines.findById(new MetricBaseline.Key(sensor, Metric.TEMPERATURE)).orElseThrow();
    }

    private static MetricHealth temperature(SensorHealthResponse sensor) {
        return sensor.metrics().stream().filter(metric -> metric.metric() == Metric.TEMPERATURE).findFirst().orElseThrow();
    }

    /** One reading every five seconds, the last one now. */
    private void insertHistory(String sensor, int readings, double lastTemperature, double risePerMinute) {
        jdbc.update("INSERT INTO temperature_alert_states(sensor_id) VALUES (?)", sensor);
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < readings; i++) {
            int secondsAgo = (readings - 1 - i) * 5;
            double noise = (i % 2 == 0 ? 0.2 : -0.2);
            jdbc.update("""
                    INSERT INTO telemetry_data(event_id,sensor_id,location,voltage,current,frequency,temperature,
                        vibration,status,timestamp) VALUES (?,?,'Test hall',230,5,50,?,2,'OK',?)""",
                    UUID.randomUUID(), sensor, lastTemperature - risePerMinute * secondsAgo / 60.0 + noise,
                    now.minusSeconds(secondsAgo));
        }
    }

    @Test
    void unusualButAllowedValueOpensOneEpisodeThatEndsAfterCalmReadings() {
        String sensor = newSensor();
        warmUp(sensor);
        assertEquals(State.HEALTHY, fleet.getSensor(sensor).state());

        telemetry.processTelemetry(reading(sensor, 65));
        telemetry.processTelemetry(reading(sensor, 70));

        SensorHealthResponse warned = fleet.getSensor(sensor);
        assertEquals(State.WARNING, warned.state());
        assertEquals("OK", warned.lastStatus().name(), "no fixed limit was exceeded");
        assertEquals(ReasonCode.UNUSUAL_VALUE, warned.reasons().getFirst().code());
        AnomalyResponse open = fleet.getAnomalies(sensor, 10).getFirst();
        assertEquals(1, fleet.getAnomalies(sensor, 10).size());
        assertEquals(2, open.unusualReadings());
        assertEquals(70, open.peakValue());
        assertEquals(45.5, open.expectedValue(), 0.5);
        assertNull(open.endedAt());

        for (int i = 0; i < 3; i++) {
            telemetry.processTelemetry(reading(sensor, 45.5));
        }
        assertNotNull(fleet.getAnomalies(sensor, 10).getFirst().endedAt());
        assertEquals(State.HEALTHY, fleet.getSensor(sensor).state());
    }

    @Test
    void repeatedDeliveryAndForbiddenValuesAreNotLearned() {
        String sensor = newSensor();
        warmUp(sensor);
        TelemetryRequest request = reading(sensor, 45.5);
        telemetry.processTelemetry(request);
        MetricBaseline before = temperatureBaseline(sensor);

        telemetry.processTelemetry(request);
        assertEquals(before.getSampleCount(), temperatureBaseline(sensor).getSampleCount());

        for (int i = 0; i < 50; i++) {
            telemetry.processTelemetry(reading(sensor, 95));
        }
        MetricBaseline after = temperatureBaseline(sensor);
        assertEquals(before.getSampleCount(), after.getSampleCount());
        assertEquals(before.getMean(), after.getMean());
        assertEquals(State.CRITICAL, fleet.getSensor(sensor).state());
    }

    @Test
    void risingTemperatureIsForecastBeforeAnyLimitIsExceeded() {
        String sensor = newSensor();
        insertHistory(sensor, 120, 70, 1.0);

        SensorHealthResponse health = fleet.getSensor(sensor);

        assertEquals(State.WARNING, health.state());
        var forecast = temperature(health).forecast();
        assertNotNull(forecast);
        assertEquals(1.0, forecast.slopePerMinute(), 0.02);
        long minutes = Duration.between(Instant.now(), forecast.expectedAt()).toMinutes();
        assertTrue(minutes >= 9 && minutes <= 10, "70 °C rising by 1 °C/min reaches 80 °C in 10 minutes, got " + minutes);
        assertTrue(fleet.getFleet().sensors().stream().anyMatch(listed -> listed.sensorId().equals(sensor)
                && temperature(listed).forecast() != null), "the fleet view agrees with the detail view");
    }

    @Test
    void healthyPastDoesNotDelayTheForecastOfARecentChange() {
        String sensor = newSensor();
        insertHistory(sensor, 72, 70, 2.0); // six minutes from 58 °C to 70 °C...
        LocalDateTime now = LocalDateTime.now();
        for (int secondsAgo = 360; secondsAgo < 840; secondsAgo += 5) { // ...after eight steady ones
            jdbc.update("""
                    INSERT INTO telemetry_data(event_id,sensor_id,voltage,current,frequency,temperature,vibration,
                        status,timestamp) VALUES (?,?,230,5,50,?,2,'OK',?)""",
                    UUID.randomUUID(), sensor, 58 + (secondsAgo % 10 == 0 ? 0.2 : -0.2), now.minusSeconds(secondsAgo));
        }

        var forecast = temperature(fleet.getSensor(sensor)).forecast();

        assertNotNull(forecast);
        assertEquals(2.0, forecast.slopePerMinute(), 0.15);
        double minutes = Duration.between(Instant.now(), forecast.expectedAt()).toSeconds() / 60.0;
        assertEquals(5, minutes, 0.6);
    }

    @Test
    void steadySensorHasNoForecastAndSilentSensorIsOffline() {
        String steady = newSensor();
        insertHistory(steady, 120, 70, 0);
        assertNull(temperature(fleet.getSensor(steady)).forecast());

        String silent = newSensor();
        insertHistory(silent, 120, 70, 1.0);
        jdbc.update("UPDATE telemetry_data SET timestamp = timestamp - interval '1 minute' WHERE sensor_id = ?", silent);
        SensorHealthResponse health = fleet.getSensor(silent);
        assertEquals(State.OFFLINE, health.state());
        assertNull(health.score());
        assertNull(temperature(health).forecast());
    }

    @Test
    void seriesKeepsEveryReadingAndTheExtremes() {
        String sensor = newSensor();
        insertHistory(sensor, 120, 70, 1.0);

        var series = fleet.getSeries(sensor, Metric.TEMPERATURE, 15, 30);

        assertEquals(30, series.bucketSeconds());
        assertEquals(120, series.buckets().stream().mapToLong(bucket -> bucket.readings()).sum());
        assertEquals(70.2, series.buckets().stream().mapToDouble(bucket -> bucket.max()).max().orElseThrow(), 0.5);
        assertTrue(series.buckets().stream().allMatch(bucket ->
                bucket.min() <= bucket.average() && bucket.average() <= bucket.max()));
    }

    @Test
    void httpContractForUnknownSensorsAndInvalidParameters() throws Exception {
        assertEquals(404, get("/api/v1/fleet/NOBODY").statusCode());
        assertEquals(400, get("/api/v1/fleet/NOBODY/series?metric=temperature&minutes=0").statusCode());
        assertEquals(400, get("/api/v1/fleet/NOBODY/series?metric=humidity").statusCode());
        assertEquals(400, get("/api/v1/anomalies?limit=1000").statusCode());
        assertEquals(200, get("/api/v1/fleet/NOBODY/series?metric=temperature").statusCode());
        assertEquals(200, get("/api/v1/fleet").statusCode());
    }

    private HttpRequest asViewer(String path) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        TestAccess.headers(port, "viewer").forEach(request::header);
        return request.build();
    }

    private HttpResponse<String> get(String path) throws Exception {
        return http.send(asViewer(path),
                HttpResponse.BodyHandlers.ofString());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void liveStreamDeliversCommittedReadingsOnly() throws Exception {
        String rolledBack = newSensor();
        String committed = newSensor();
        var response = http.send(asViewer("/api/v1/live"),
                HttpResponse.BodyHandlers.ofInputStream());
        try (var lines = new BufferedReader(new InputStreamReader(response.body()))) {
            assertEquals(":connected", lines.readLine());
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                telemetry.processTelemetry(reading(rolledBack, 45));
                status.setRollbackOnly();
            });
            telemetry.processTelemetry(reading(committed, 45));

            String line;
            do {
                line = lines.readLine();
                assertFalse(line.contains(rolledBack));
            } while (!line.contains(committed));
            assertTrue(line.startsWith("data:") && line.contains("\"temperature\":45.0"), line);
        }
    }
}
