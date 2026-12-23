package de.iot.hub.telemetry.exception;

public class SensorNotFoundException extends RuntimeException {
    public SensorNotFoundException(String sensorId) {
        super("Unknown sensor: " + sensorId);
    }
}
