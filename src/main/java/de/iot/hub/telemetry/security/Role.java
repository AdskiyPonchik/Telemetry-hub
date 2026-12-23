package de.iot.hub.telemetry.security;

/** Every role also has the rights of the ones before it. */
public enum Role {
    /** Reads measurements, incidents and the fleet page. */
    VIEWER,
    /** Also acknowledges incidents. */
    OPERATOR,
    /** Also manages device keys and sees internal metrics. */
    ADMIN
}
