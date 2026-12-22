package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.TelemetryProperties;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.model.SensorThresholds;
import java.util.EnumMap;
import java.util.Map;

/** Allowed range of a metric; a missing side has no limit. A value equal to a limit is still allowed. */
public record MetricLimits(Double min, Double max) {

    public boolean allows(double value) {
        return (min == null || value >= min) && (max == null || value <= max);
    }

    public static Map<Metric, MetricLimits> of(TelemetryProperties properties, SensorThresholds sensor) {
        var defaults = properties.getThresholds();
        Double maxTemperature = sensor == null ? defaults.getDefaultMaxTemperature() : sensor.getMaxTemperature();
        Double maxVibration = sensor == null ? defaults.getDefaultMaxVibration() : sensor.getMaxVibration();
        Map<Metric, MetricLimits> limits = new EnumMap<>(Metric.class);
        limits.put(Metric.VOLTAGE, new MetricLimits(properties.getVoltage().getMin(), properties.getVoltage().getMax()));
        limits.put(Metric.CURRENT, new MetricLimits(null, null));
        limits.put(Metric.FREQUENCY, new MetricLimits(properties.getFrequency().getMin(), properties.getFrequency().getMax()));
        limits.put(Metric.TEMPERATURE, new MetricLimits(null, maxTemperature));
        limits.put(Metric.VIBRATION, new MetricLimits(null, maxVibration));
        return limits;
    }
}
