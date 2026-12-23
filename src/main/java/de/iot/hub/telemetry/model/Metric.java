package de.iot.hub.telemetry.model;

import java.util.function.ToDoubleFunction;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** The measured quantities the hub learns, watches and forecasts. */
@Getter
@RequiredArgsConstructor
public enum Metric {
    VOLTAGE("voltage", 0.5, Telemetry::getVoltage),
    CURRENT("current", 0.05, Telemetry::getCurrent),
    FREQUENCY("frequency", 0.01, Telemetry::getFrequency),
    TEMPERATURE("temperature", 0.3, Telemetry::getTemperature),
    VIBRATION("vibration", 0.05, Telemetry::getVibration);

    /** Column of telemetry_data; a fixed whitelist, so it is safe to place in SQL text. */
    private final String column;
    /** Smallest deviation treated as real, so a perfectly steady signal does not alarm on rounding. */
    private final double minDeviation;
    private final ToDoubleFunction<Telemetry> reader;

    public double read(Telemetry telemetry) {
        return reader.applyAsDouble(telemetry);
    }
}
