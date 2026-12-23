package de.iot.hub.telemetry.config;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/** Tuning of baselines, anomaly detection and forecasts. Defaults are explained in docs/predictive-monitoring.md. */
@Getter
@Setter
@Validated
@ConfigurationProperties(prefix = "telemetry.insights")
public class InsightProperties {

    /** Readings needed before a sensor's normal range is trusted. */
    @Min(2)
    private int warmupReadings = 30;

    /**
     * How far back "normal" reaches. Measured in time, not readings, so sensors with different rhythms
     * remember equally long; a day also covers the usual difference between day and night.
     */
    @Min(1)
    private int memoryHours = 24;

    /** A reading this many deviations away from normal is unusual. */
    @DecimalMin("1.0")
    private double anomalyScore = 5.0;

    /** Consecutive calm readings that end an anomaly episode. */
    @Min(1)
    private int calmReadings = 3;

    /** Longest history a trend line may be fitted to; a shorter part is used after a change in behaviour. */
    @Min(1)
    private int trendWindowMinutes = 15;

    @Min(3)
    private int trendMinReadings = 20;

    @Min(1)
    private int trendMinSpanSeconds = 120;

    /** Share of the signal's movement the straight line must explain (R²). */
    @DecimalMin("0.0")
    @DecimalMax("1.0")
    private double trendMinFit = 0.6;

    /** A forecast never reaches further ahead than this many times the observed span. */
    @DecimalMin("0.1")
    private double trendMaxExtrapolation = 4.0;

    /** A sensor is offline after this many of its own usual intervals without data... */
    @Min(2)
    private int offlineAfterIntervals = 5;

    /** ...but never sooner than this. */
    @Min(1)
    private int offlineMinSeconds = 30;
}
