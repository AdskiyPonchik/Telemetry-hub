package de.iot.hub.telemetry.dto;

import de.iot.hub.telemetry.model.TelemetryStatus;
import java.time.Instant;
import java.util.List;

/** Published once a new reading is committed. {@code anomalies} holds episodes it opened or closed. */
public record LiveEvent(String sensorId, TelemetryStatus status, Instant receivedAt,
                        double voltage, double current, double frequency, double temperature, double vibration,
                        List<AnomalyResponse> anomalies) {
}
