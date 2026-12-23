package de.iot.hub.telemetry.dto;

/** The only answer that ever contains the key itself. */
public record IssuedDeviceKeyResponse(Long id, String sensorId, String key) {
}
