package de.iot.hub.telemetry.security;

import org.jspecify.annotations.Nullable;

/** The authenticated sender of readings. Without a sensorId it is a trusted gateway that reports for all sensors. */
public record Device(@Nullable String sensorId) {
    public static final String ROLE = "DEVICE";

    public boolean mayReport(String reportedSensorId) {
        return sensorId == null || sensorId.equals(reportedSensorId);
    }
}
