package de.iot.hub.telemetry.exception;

public class TooManyLiveViewersException extends RuntimeException {
    public TooManyLiveViewersException(int limit) {
        super("The live stream already serves its maximum of " + limit + " viewers");
    }
}
