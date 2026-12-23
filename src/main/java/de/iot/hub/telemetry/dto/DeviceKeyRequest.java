package de.iot.hub.telemetry.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record DeviceKeyRequest(@NotBlank @Size(max = 255) String sensorId) {
}
