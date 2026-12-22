package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.InsightProperties;
import de.iot.hub.telemetry.dto.ForecastResponse;
import de.iot.hub.telemetry.service.TrendForecaster.Trend;
import de.iot.hub.telemetry.model.Metric;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TrendForecasterTest {
    private static final Instant LAST = Instant.parse("2026-12-22T12:10:00Z");
    private static final MetricLimits MAX_80 = new MetricLimits(null, 80.0);
    private static final double NOISE = 0.16;

    private final TrendForecaster forecaster = new TrendForecaster(new InsightProperties());

    /** Evenly spaced readings, one every five seconds, ending at {@code value}. */
    private static Trend trend(int minutes, double value, double slopePerMinute, double fit, double residual) {
        double span = minutes * 60;
        long readings = minutes * 12L;
        return new Trend(readings, LAST.minusSeconds(minutes * 60L), LAST, value, slopePerMinute / 60, fit,
                residual, NOISE, span / 2, readings * span * span / 12);
    }

    private Optional<ForecastResponse> forecast(MetricLimits limits, Trend... candidates) {
        return forecaster.forecast(Metric.TEMPERATURE, List.of(candidates), List.of(), limits);
    }

    @Test
    void predictsWhenARisingLineMeetsTheUpperLimit() {
        var forecast = forecast(MAX_80, trend(10, 65, 0.5, 0.95, NOISE)).orElseThrow();

        assertEquals(80, forecast.limit());
        assertEquals(LAST.plusSeconds(30 * 60), forecast.expectedAt());
        assertTrue(forecast.earliest().isBefore(forecast.expectedAt()));
        assertTrue(forecast.latest().isAfter(forecast.expectedAt()));
    }

    @Test
    void predictsWhenAFallingLineMeetsTheLowerLimit() {
        var forecast = forecast(new MetricLimits(198.0, 242.0), trend(10, 208, -1, 0.95, NOISE)).orElseThrow();

        assertEquals(198, forecast.limit());
        assertEquals(LAST.plusSeconds(600), forecast.expectedAt());
    }

    @Test
    void rangeWidensWithTheDistanceToTheLimit() {
        var near = forecast(MAX_80, trend(10, 78, 0.5, 0.95, NOISE)).orElseThrow();
        var far = forecast(MAX_80, trend(10, 65, 0.5, 0.95, NOISE)).orElseThrow();

        assertTrue(width(far).compareTo(width(near)) > 0);
    }

    private static Duration width(ForecastResponse forecast) {
        return Duration.between(forecast.earliest(), forecast.latest());
    }

    @Test
    void usesTheLongestStraightStretchSoTheHealthyPastDoesNotDiluteTheTrend() {
        Trend bent = trend(15, 68, 0.8, 0.8, 4.0);
        Trend straight = trend(7, 70, 2, 0.98, NOISE);
        Trend shorter = trend(5, 70, 2.2, 0.95, NOISE);

        assertEquals(2, forecast(MAX_80, bent, straight, shorter).orElseThrow().slopePerMinute(), 1e-9);
        assertTrue(forecast(MAX_80, bent).isEmpty(), "a curve must not be extended as a line");
    }

    @Test
    void acceleratingWearIsForecastEarlierThanAStraightLineWouldSay() {
        MetricLimits max10 = new MetricLimits(null, 10.0);
        Trend line = trend(5, 5, 0.5, 0.9, 0.01);
        // ln(5) growing by 0.1 per minute: the same speed right now, but doubling every seven minutes
        Trend curve = new Trend(120, LAST.minusSeconds(600), LAST, Math.log(5), 0.1 / 60, 0.97,
                0.0009, 0.0009, 300, 120 * 600.0 * 600 / 12);

        var straight = forecaster.forecast(Metric.VIBRATION, List.of(line), List.of(), max10).orElseThrow();
        var accelerating = forecaster.forecast(Metric.VIBRATION, List.of(line), List.of(curve), max10).orElseThrow();

        assertFalse(straight.accelerating());
        assertTrue(accelerating.accelerating());
        assertEquals(0.5, accelerating.slopePerMinute(), 1e-9);
        assertEquals(5, accelerating.currentValue(), 1e-9);
        assertEquals(10, Duration.between(LAST, straight.expectedAt()).toSeconds() / 60.0, 0.1);
        assertEquals(Math.log(2) / 0.1, Duration.between(LAST, accelerating.expectedAt()).toSeconds() / 60.0, 0.1);
    }

    @Test
    void declinesWhenTheDataDoesNotSupportAForecast() {
        assertTrue(forecast(MAX_80, trend(10, 65, 0.5, 0.3, NOISE)).isEmpty(), "no clear line");
        assertTrue(forecast(MAX_80, trend(10, 65, -0.5, 0.95, NOISE)).isEmpty(), "moving away from the limit");
        assertTrue(forecast(MAX_80, trend(10, 65, 0.1, 0.95, NOISE)).isEmpty(), "too far ahead for ten minutes of data");
        assertTrue(forecast(MAX_80, trend(10, 81, 0.5, 0.95, NOISE)).isEmpty(), "already beyond the limit");
        assertTrue(forecast(new MetricLimits(null, null), trend(10, 65, 0.5, 0.95, NOISE)).isEmpty(), "no limit");
        assertTrue(forecast(MAX_80, trend(1, 79, 1, 0.95, NOISE)).isEmpty(), "observed too briefly");
        assertTrue(forecast(MAX_80).isEmpty(), "no readings");
    }
}
