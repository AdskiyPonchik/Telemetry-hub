package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.InsightProperties;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.MetricBaseline;
import java.time.Duration;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Pure statistics: how far a value is from a sensor's normal, and how normal moves with new data. */
@Component
@RequiredArgsConstructor
public class BaselineModel {
    /** An unusual value may pull the baseline only as strongly as a value this many deviations away. */
    private static final double MAX_TRAINING_SCORE = 3.0;
    /** Keeps the first reading after a long silence from replacing everything learned before. */
    private static final double MAX_TIME_WEIGHT = 0.02;

    private final InsightProperties properties;

    public boolean isReady(MetricBaseline baseline) {
        return baseline.getSampleCount() >= properties.getWarmupReadings();
    }

    public double deviation(MetricBaseline baseline) {
        return Math.max(Math.sqrt(baseline.getVariance()), baseline.getMetric().getMinDeviation());
    }

    /** Signed distance from normal, in deviations; zero while the baseline is still learning. */
    public double score(MetricBaseline baseline, double value) {
        return isReady(baseline) ? (value - baseline.getMean()) / deviation(baseline) : 0.0;
    }

    public boolean isUnusual(double score) {
        return Math.abs(score) >= properties.getAnomalyScore();
    }

    /**
     * Moves the baseline towards the value. All readings count equally until the memory is filled; from
     * then on older ones fade out. Unusual values are pulled in first: one spike barely moves the baseline,
     * while a lasting new level is eventually accepted as normal.
     */
    public void learn(MetricBaseline baseline, double value, Instant now) {
        double used = value;
        if (isReady(baseline)) {
            double reach = MAX_TRAINING_SCORE * deviation(baseline);
            used = Math.clamp(value, baseline.getMean() - reach, baseline.getMean() + reach);
        }
        double elapsed = Math.max(0, Duration.between(baseline.getUpdatedAt(), now).toMillis());
        double memory = Duration.ofHours(properties.getMemoryHours()).toMillis();
        double weight = Math.max(1.0 / (baseline.getSampleCount() + 1), Math.min(MAX_TIME_WEIGHT, elapsed / memory));
        double difference = used - baseline.getMean();
        double step = weight * difference;
        baseline.setMean(baseline.getMean() + step);
        baseline.setVariance((1 - weight) * (baseline.getVariance() + difference * step));
        baseline.setSampleCount(baseline.getSampleCount() + 1);
        baseline.setUpdatedAt(now);
    }

    public MetricBaseline empty(String sensorId, Metric metric, Instant now) {
        return new MetricBaseline(sensorId, metric, 0, 0.0, 0.0, now);
    }
}
