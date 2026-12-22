package de.iot.hub.telemetry.dto;

import java.time.Instant;

/**
 * When a metric reaches its limit if the current trend continues.
 *
 * @param currentValue   value of the trend line at the last reading
 * @param slopePerMinute change of the metric per minute at the last reading
 * @param accelerating   true if the change grows with the value, false if it is constant
 * @param fit            R² of the trend line, from 0 to 1
 * @param earliest       start of the plausible range
 * @param latest         end of the plausible range
 */
public record ForecastResponse(double limit, double currentValue, double slopePerMinute, boolean accelerating,
                               double fit, Instant expectedAt, Instant earliest, Instant latest) {
}
