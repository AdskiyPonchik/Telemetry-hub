package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.InsightProperties;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.MetricAnomaly;
import de.iot.hub.telemetry.model.MetricBaseline;
import de.iot.hub.telemetry.model.Telemetry;
import de.iot.hub.telemetry.repository.MetricAnomalyRepository;
import de.iot.hub.telemetry.repository.MetricBaselineRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Learns each sensor's normal range from accepted readings and records when a metric leaves it. */
@Service
@RequiredArgsConstructor
public class InsightService {
    private final MetricBaselineRepository baselines;
    private final MetricAnomalyRepository anomalies;
    private final BaselineModel model;
    private final InsightProperties properties;

    /**
     * Must run inside the ingestion transaction: the caller holds the sensor lock, so readings of one
     * sensor are learned one at a time and a repeated delivery is never learned twice.
     *
     * @return episodes that this reading opened or closed
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<MetricAnomaly> observe(Telemetry reading, Map<Metric, MetricLimits> limits, Instant now) {
        String sensorId = reading.getSensorId();
        Map<Metric, MetricBaseline> known = baselines.findBySensorId(sensorId).stream()
                .collect(Collectors.toMap(MetricBaseline::getMetric, Function.identity()));
        Map<Metric, MetricAnomaly> active = anomalies.findBySensorIdAndEndedAtIsNull(sensorId).stream()
                .collect(Collectors.toMap(MetricAnomaly::getMetric, Function.identity()));

        List<MetricAnomaly> changed = new ArrayList<>();
        for (Metric metric : Metric.values()) {
            double value = metric.read(reading);
            MetricBaseline baseline = known.getOrDefault(metric, model.empty(sensorId, metric, now));
            double score = model.score(baseline, value);

            MetricAnomaly episode = active.get(metric);
            if (model.isUnusual(score)) {
                if (episode == null) {
                    changed.add(anomalies.save(open(baseline, value, score, now)));
                } else {
                    extend(episode, value, score);
                }
            } else if (episode != null && calmDown(episode, now)) {
                changed.add(episode);
            }

            // A forbidden value must never become "normal", however long it lasts.
            if (limits.get(metric).allows(value)) {
                model.learn(baseline, value, now);
                baselines.save(baseline);
            }
        }
        return changed;
    }

    private MetricAnomaly open(MetricBaseline baseline, double value, double score, Instant now) {
        return MetricAnomaly.builder()
                .sensorId(baseline.getSensorId())
                .metric(baseline.getMetric())
                .startedAt(now)
                .expectedValue(baseline.getMean())
                .expectedDeviation(model.deviation(baseline))
                .peakValue(value)
                .peakScore(score)
                .unusualReadings(1)
                .build();
    }

    private void extend(MetricAnomaly episode, double value, double score) {
        episode.setUnusualReadings(episode.getUnusualReadings() + 1);
        episode.setCalmReadings(0);
        if (Math.abs(score) > Math.abs(episode.getPeakScore())) {
            episode.setPeakScore(score);
            episode.setPeakValue(value);
        }
    }

    private boolean calmDown(MetricAnomaly episode, Instant now) {
        episode.setCalmReadings(episode.getCalmReadings() + 1);
        if (episode.getCalmReadings() < properties.getCalmReadings()) {
            return false;
        }
        episode.setEndedAt(now);
        return true;
    }
}
