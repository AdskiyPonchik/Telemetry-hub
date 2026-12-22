package de.iot.hub.telemetry.dto;

import java.time.Instant;

public record DeviceKeyResponse(Long id, String sensorId, Instant createdAt, Instant revokedAt) {
}
