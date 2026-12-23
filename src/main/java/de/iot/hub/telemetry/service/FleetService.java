package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.InsightProperties;
import de.iot.hub.telemetry.config.TelemetryProperties;
import de.iot.hub.telemetry.dto.AnomalyResponse;
import de.iot.hub.telemetry.dto.FleetResponse;
import de.iot.hub.telemetry.dto.ForecastResponse;
import de.iot.hub.telemetry.dto.MetricSeriesResponse;
import de.iot.hub.telemetry.dto.SensorHealthResponse;
import de.iot.hub.telemetry.dto.SensorHealthResponse.MetricHealth;
import de.iot.hub.telemetry.dto.SensorHealthResponse.State;
import de.iot.hub.telemetry.exception.SensorNotFoundException;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.MetricAnomaly;
import de.iot.hub.telemetry.model.MetricBaseline;
import de.iot.hub.telemetry.model.SensorThresholds;
import de.iot.hub.telemetry.model.Telemetry;
import de.iot.hub.telemetry.repository.FleetQueryRepository;
import de.iot.hub.telemetry.repository.FleetQueryRepository.SensorWindow;
import de.iot.hub.telemetry.repository.MetricAnomalyRepository;
import de.iot.hub.telemetry.repository.MetricBaselineRepository;
import de.iot.hub.telemetry.repository.SensorThresholdRepository;
import de.iot.hub.telemetry.repository.TemperatureIncidentRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers "how is the equipment doing, and what will fail next?". The number of queries is fixed:
 * it does not grow with the number of sensors.
 */
@Service
@RequiredArgsConstructor
public class FleetService {
    private final FleetQueryRepository queries;
    private final MetricBaselineRepository baselines;
    private final MetricAnomalyRepository anomalies;
    private final TemperatureIncidentRepository incidents;
    private final SensorThresholdRepository thresholds;
    private final TelemetryProperties telemetryProperties;
    private final InsightProperties properties;
    private final BaselineModel model;
    private final TrendForecaster forecaster;
    private final HealthEvaluator evaluator;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public FleetResponse getFleet() {
        Instant now = clock.instant();
        Map<String, List<MetricBaseline>> learned = baselines.findAll().stream()
                .collect(Collectors.groupingBy(MetricBaseline::getSensorId));
        Map<String, List<MetricAnomaly>> active = anomalies.findByEndedAtIsNull().stream()
                .collect(Collectors.groupingBy(MetricAnomaly::getSensorId));
        Set<String> withIncident = new HashSet<>(incidents.findSensorIdsWithActiveIncident());
        Map<String, SensorThresholds> configured = thresholds.findAll().stream()
                .collect(Collectors.toMap(SensorThresholds::getSensorId, Function.identity()));
        Map<String, SensorWindow> windows = findWindows(null, now);

        List<SensorHealthResponse> sensors = queries.findNewest(null).stream()
                .map(newest -> {
                    String id = newest.getSensorId();
                    return assess(newest, windows.get(id), learned.getOrDefault(id, List.of()),
                            active.getOrDefault(id, List.of()), withIncident.contains(id), configured.get(id), now);
                })
                .sorted(Comparator.comparing(SensorHealthResponse::state)
                        .thenComparing(SensorHealthResponse::score, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SensorHealthResponse::sensorId))
                .toList();

        Map<State, Long> summary = new EnumMap<>(State.class);
        for (State state : State.values()) {
            summary.put(state, sensors.stream().filter(sensor -> sensor.state() == state).count());
        }
        return new FleetResponse(now, summary, sensors);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public SensorHealthResponse getSensor(String sensorId) {
        Instant now = clock.instant();
        Telemetry newest = queries.findNewest(sensorId).stream().findFirst()
                .orElseThrow(() -> new SensorNotFoundException(sensorId));
        return assess(newest, findWindows(sensorId, now).get(sensorId),
                baselines.findBySensorId(sensorId), anomalies.findBySensorIdAndEndedAtIsNull(sensorId),
                incidents.existsBySensorIdAndRecoveredAtIsNull(sensorId),
                thresholds.findById(sensorId).orElse(null), now);
    }

    @Transactional(readOnly = true)
    public MetricSeriesResponse getSeries(String sensorId, Metric metric, int minutes, int points) {
        Instant to = clock.instant();
        Instant from = to.minus(Duration.ofMinutes(minutes));
        long bucketSeconds = Math.max(1, Math.ceilDiv(minutes * 60L, points));
        return new MetricSeriesResponse(sensorId, metric, from, to, bucketSeconds,
                queries.findSeries(sensorId, metric, from, to, bucketSeconds));
    }

    /** @param sensorId null for every sensor */
    @Transactional(readOnly = true)
    public List<AnomalyResponse> getAnomalies(String sensorId, int limit) {
        List<MetricAnomaly> found = sensorId == null
                ? anomalies.findAllByOrderByIdDesc(Limit.of(limit))
                : anomalies.findBySensorIdOrderByIdDesc(sensorId, Limit.of(limit));
        return found.stream().map(AnomalyResponse::from).toList();
    }

    private Map<String, SensorWindow> findWindows(String sensorId, Instant now) {
        Duration window = Duration.ofMinutes(properties.getTrendWindowMinutes());
        return queries.findWindows(sensorId, now.minus(window), window,
                Duration.ofSeconds(properties.getTrendMinSpanSeconds()));
    }

    private SensorHealthResponse assess(Telemetry newest, SensorWindow window, List<MetricBaseline> learned,
                                        List<MetricAnomaly> active, boolean incidentActive,
                                        SensorThresholds configured, Instant now) {
        Instant lastSeen = queries.toInstant(newest.getTimestamp());
        boolean offline = isOffline(window, lastSeen, now);
        Map<Metric, MetricLimits> limits = MetricLimits.of(telemetryProperties, configured);
        Map<Metric, MetricBaseline> byMetric = learned.stream()
                .collect(Collectors.toMap(MetricBaseline::getMetric, Function.identity()));
        Set<Metric> unusual = active.stream().map(MetricAnomaly::getMetric).collect(Collectors.toSet());

        List<MetricHealth> metrics = new ArrayList<>();
        boolean learning = false;
        for (Metric metric : Metric.values()) {
            double value = metric.read(newest);
            MetricLimits range = limits.get(metric);
            MetricBaseline baseline = byMetric.getOrDefault(metric, model.empty(newest.getSensorId(), metric, now));
            boolean ready = model.isReady(baseline);
            learning |= !ready;
            // An offline sensor's trend describes the past, so it predicts nothing.
            ForecastResponse forecast = offline || window == null || !range.allows(value) ? null
                    : forecaster.forecast(metric, window.trends().getOrDefault(metric, List.of()),
                            metric == Metric.VIBRATION ? window.vibrationGrowth() : List.of(), range).orElse(null);
            metrics.add(new MetricHealth(metric, value, ready ? baseline.getMean() : null,
                    ready ? model.deviation(baseline) : null, model.score(baseline, value),
                    baseline.getSampleCount(), range.min(), range.max(), unusual.contains(metric), forecast));
        }
        var health = evaluator.evaluate(metrics, incidentActive, offline, learning, now);
        return new SensorHealthResponse(newest.getSensorId(), newest.getLocation(), health.state(), health.score(),
                newest.getStatus(), lastSeen, health.reasons(), metrics);
    }

    /**
     * Judged by the sensor's own rhythm: ten quiet seconds mean nothing if it reports once a minute.
     * A sensor slower than the trend window has no rhythm here and is offline once the window is empty.
     */
    private boolean isOffline(SensorWindow window, Instant lastSeen, Instant now) {
        Duration silence = Duration.between(lastSeen, now);
        if (window == null || window.readings() < 2) {
            return silence.compareTo(Duration.ofMinutes(properties.getTrendWindowMinutes())) > 0;
        }
        Duration usual = Duration.between(window.first(), window.last()).dividedBy(window.readings() - 1);
        Duration allowed = usual.multipliedBy(properties.getOfflineAfterIntervals());
        Duration minimum = Duration.ofSeconds(properties.getOfflineMinSeconds());
        return silence.compareTo(allowed.compareTo(minimum) > 0 ? allowed : minimum) > 0;
    }
}
