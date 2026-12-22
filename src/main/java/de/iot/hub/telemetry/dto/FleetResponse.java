package de.iot.hub.telemetry.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/** Every known sensor, most urgent first. */
public record FleetResponse(Instant generatedAt, Map<SensorHealthResponse.State, Long> summary,
                            List<SensorHealthResponse> sensors) {
}
