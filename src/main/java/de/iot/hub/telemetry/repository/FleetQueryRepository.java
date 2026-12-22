package de.iot.hub.telemetry.repository;

import de.iot.hub.telemetry.dto.MetricSeriesResponse.Bucket;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.Telemetry;
import de.iot.hub.telemetry.model.TelemetryStatus;
import de.iot.hub.telemetry.service.TrendForecaster.Trend;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read-only PostgreSQL queries that JPQL cannot express: newest row per sensor, trend lines and time buckets.
 * Reading timestamps are stored without a zone in the JVM's zone, so they are converted here.
 */
@Repository
@RequiredArgsConstructor
public class FleetQueryRepository {
    private static final String NEWEST_PER_SENSOR = """
            SELECT newest.*
            FROM temperature_alert_states known
            CROSS JOIN LATERAL (
                SELECT * FROM telemetry_data t WHERE t.sensor_id = known.sensor_id
                  AND t.event_id IS NOT NULL -- rows from before event ids may lack metrics
                ORDER BY t.timestamp DESC, t.id DESC LIMIT 1
            ) newest
            WHERE :sensorId::varchar IS NULL OR known.sensor_id = :sensorId
            """;

    /** A constant growth rate is a straight line on a logarithmic scale. */
    private static final String VIBRATION_LOG = "vibration_log";

    /** Each further stretch is this much shorter than the previous one: 15 min, 10.5 min, 7.4 min... */
    private static final double STRETCH_RATIO = 0.7;

    /**
     * One row per sensor and stretch. x is seconds since the window start, which keeps the sums precise.
     * Half the variance of neighbouring differences is the variance of the noise alone.
     */
    private static final String TRENDS = """
            WITH readings AS (
                SELECT sensor_id, timestamp, extract(epoch FROM timestamp - :since)::double precision AS x, %1$s
                FROM temperature_alert_states known
                CROSS JOIN LATERAL ( -- one index range per sensor; the age of the table does not matter
                    SELECT t.id, t.timestamp, t.voltage, t.current, t.frequency, t.temperature, t.vibration,
                           ln(nullif(t.vibration, 0)) AS vibration_log
                    FROM telemetry_data t WHERE t.sensor_id = known.sensor_id AND t.timestamp >= :since
                ) recent
                WHERE :sensorId::varchar IS NULL OR known.sensor_id = :sensorId
                WINDOW neighbours AS (PARTITION BY sensor_id ORDER BY timestamp, id)
            ), stretches AS (
                SELECT step, :windowSeconds * (1 - power(:ratio::double precision, step)) AS starts_at
                FROM generate_series(0, 20) AS step
                WHERE step = 0 OR :windowSeconds * power(:ratio::double precision, step) >= :minSpanSeconds
            )
            SELECT sensor_id, step, count(*) AS readings, min(timestamp) AS first_at, max(timestamp) AS last_at,
                   max(x) - avg(x) AS from_centre, var_pop(x) * count(*) AS time_spread, %2$s
            FROM readings JOIN stretches ON x >= starts_at
            GROUP BY sensor_id, step ORDER BY sensor_id, step
            """.formatted(
            perMetric("%1$s, %1$s - lag(%1$s) OVER neighbours AS %1$s_change"),
            perMetric("""
                    regr_slope(%1$s, x) AS %1$s_slope, coalesce(regr_r2(%1$s, x), 0) AS %1$s_fit,
                    regr_intercept(%1$s, x) + regr_slope(%1$s, x) * max(x) AS %1$s_value,
                    greatest(0, regr_syy(%1$s, x) * (1 - coalesce(regr_r2(%1$s, x), 1)))
                        / nullif(count(*) - 2, 0) AS %1$s_residual,
                    var_samp(%1$s_change) / 2 AS %1$s_noise"""));

    private static String perMetric(String columns) {
        return Stream.concat(Arrays.stream(Metric.values()).map(Metric::getColumn), Stream.of(VIBRATION_LOG))
                .map(columns::formatted)
                .collect(Collectors.joining(",\n"));
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    /**
     * Recent activity of one sensor. Lines start with the longest stretch.
     *
     * @param vibrationGrowth lines through the logarithm of the vibration
     */
    public record SensorWindow(long readings, Instant first, Instant last, Map<Metric, List<Trend>> trends,
                               List<Trend> vibrationGrowth) {
    }

    /** @param sensorId null for every sensor */
    public List<Telemetry> findNewest(String sensorId) {
        return jdbc.sql(NEWEST_PER_SENSOR).param("sensorId", sensorId).query((row, index) -> Telemetry.builder()
                .id(row.getLong("id"))
                .sensorId(row.getString("sensor_id"))
                .location(row.getString("location"))
                .voltage(row.getDouble("voltage"))
                .current(row.getDouble("current"))
                .frequency(row.getDouble("frequency"))
                .temperature(row.getDouble("temperature"))
                .vibration(row.getDouble("vibration"))
                .status(TelemetryStatus.valueOf(row.getString("status")))
                .timestamp(row.getObject("timestamp", LocalDateTime.class))
                .build()).list();
    }

    /**
     * @param sensorId null for every sensor
     * @param minSpan  shortest stretch worth fitting a line to
     */
    public Map<String, SensorWindow> findWindows(String sensorId, Instant since, Duration window, Duration minSpan) {
        Map<String, SensorWindow> windows = new HashMap<>();
        jdbc.sql(TRENDS)
                .param("sensorId", sensorId)
                .param("since", toLocal(since))
                .param("windowSeconds", window.toSeconds())
                .param("minSpanSeconds", minSpan.toSeconds())
                .param("ratio", STRETCH_RATIO)
                .query(row -> {
                    long readings = row.getLong("readings");
                    Instant first = toInstant(row.getObject("first_at", LocalDateTime.class));
                    Instant last = toInstant(row.getObject("last_at", LocalDateTime.class));
                    // Rows arrive longest stretch first, so the first one describes the whole window.
                    SensorWindow found = windows.computeIfAbsent(row.getString("sensor_id"),
                            id -> new SensorWindow(readings, first, last, new EnumMap<>(Metric.class), new ArrayList<>()));
                    if (readings <= 2) {
                        return;
                    }
                    for (Metric metric : Metric.values()) {
                        addTrend(found.trends().computeIfAbsent(metric, key -> new ArrayList<>()),
                                row, metric.getColumn(), readings, first, last);
                    }
                    addTrend(found.vibrationGrowth(), row, VIBRATION_LOG, readings, first, last);
                });
        return windows;
    }

    private static void addTrend(List<Trend> trends, ResultSet row, String name,
                                 long readings, Instant first, Instant last) throws SQLException {
        double slope = row.getDouble(name + "_slope");
        if (!row.wasNull()) {
            trends.add(new Trend(readings, first, last, row.getDouble(name + "_value"), slope,
                    row.getDouble(name + "_fit"), row.getDouble(name + "_residual"), row.getDouble(name + "_noise"),
                    row.getDouble("from_centre"), row.getDouble("time_spread")));
        }
    }

    public List<Bucket> findSeries(String sensorId, Metric metric, Instant from, Instant to, long bucketSeconds) {
        return jdbc.sql("""
                SELECT date_bin(make_interval(secs => :bucketSeconds), timestamp, :from) AS bucket,
                       avg(%1$s) AS average, min(%1$s) AS lowest, max(%1$s) AS highest, count(*) AS readings
                FROM telemetry_data
                WHERE sensor_id = :sensorId AND timestamp >= :from AND timestamp <= :to
                GROUP BY bucket ORDER BY bucket
                """.formatted(metric.getColumn()))
                .param("bucketSeconds", bucketSeconds)
                .param("sensorId", sensorId)
                .param("from", toLocal(from))
                .param("to", toLocal(to))
                .query((row, index) -> new Bucket(toInstant(row.getObject("bucket", LocalDateTime.class)),
                        row.getDouble("average"), row.getDouble("lowest"), row.getDouble("highest"),
                        row.getLong("readings")))
                .list();
    }

    public Instant toInstant(LocalDateTime stored) {
        return stored.atZone(clock.getZone()).toInstant();
    }

    private LocalDateTime toLocal(Instant instant) {
        return LocalDateTime.ofInstant(instant, clock.getZone());
    }
}
