package de.iot.hub.telemetry.dto;

import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.TelemetryStatus;
import java.time.Instant;
import java.util.List;

/**
 * Current condition of one sensor.
 *
 * @param score   0 to 100, exactly 100 minus the penalties of {@code reasons}; null while offline
 * @param reasons why the score is not 100, largest penalty first
 */
public record SensorHealthResponse(String sensorId, String location, State state, Integer score,
                                   TelemetryStatus lastStatus, Instant lastSeen,
                                   List<Reason> reasons, List<MetricHealth> metrics) {

    /** Ordered from most to least urgent. */
    public enum State { CRITICAL, WARNING, OFFLINE, LEARNING, HEALTHY }

    public enum ReasonCode { LIMIT_EXCEEDED, TEMPERATURE_INCIDENT, LIMIT_FORECAST, UNUSUAL_VALUE }

    public record Reason(ReasonCode code, Metric metric, int penalty) {
    }

    /**
     * @param normal    learned usual value; null while learning
     * @param deviation learned usual spread; null while learning
     * @param score     signed distance of the last value from normal, in deviations
     */
    public record MetricHealth(Metric metric, double value, Double normal, Double deviation, double score,
                               long learnedFrom, Double min, Double max, boolean anomalous,
                               ForecastResponse forecast) {
    }
}
