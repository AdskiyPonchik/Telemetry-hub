package de.iot.hub.telemetry.exception;

public class DeviceKeyNotFoundException extends RuntimeException {
    public DeviceKeyNotFoundException(Long id) {
        super("No device key found with id: " + id);
    }
}
