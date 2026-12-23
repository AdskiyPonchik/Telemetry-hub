package de.iot.hub.telemetry.dto;

import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.MetricAnomaly;
import java.time.Instant;

public record AnomalyResponse(Long id, String sensorId, Metric metric, Instant startedAt, Instant endedAt,
                              double expectedValue, double expectedDeviation, double peakValue, double peakScore,
                              int unusualReadings) {

    public static AnomalyResponse from(MetricAnomaly anomaly) {
        return new AnomalyResponse(anomaly.getId(), anomaly.getSensorId(), anomaly.getMetric(),
                anomaly.getStartedAt(), anomaly.getEndedAt(), anomaly.getExpectedValue(),
                anomaly.getExpectedDeviation(), anomaly.getPeakValue(), anomaly.getPeakScore(),
                anomaly.getUnusualReadings());
    }
}
