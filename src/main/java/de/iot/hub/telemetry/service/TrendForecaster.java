package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.config.InsightProperties;
import de.iot.hub.telemetry.dto.ForecastResponse;
import de.iot.hub.telemetry.model.Metric;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Extends a fitted trend to the nearest limit, or declines when the data does not support it. */
@Component
@RequiredArgsConstructor
public class TrendForecaster {
    /** Two standard errors on each side: roughly a 95% range. */
    private static final double RANGE_ERRORS = 2.0;

    private final InsightProperties properties;

    /**
     * Least-squares line over one stretch of recent history.
     *
     * @param value             the line's value at {@code last}, less noisy than the last reading itself
     * @param fit               R², the share of the movement that the line explains
     * @param residualVariance  scatter of the readings around the line
     * @param noiseVariance     scatter between neighbouring readings, which no trend can influence
     * @param secondsFromCentre distance from the average reading time to {@code last}
     * @param timeSpread        sum of squared distances of the reading times from their average
     */
    public record Trend(long readings, Instant first, Instant last, double value, double slopePerSecond, double fit,
                        double residualVariance, double noiseVariance, double secondsFromCentre, double timeSpread) {

        double spanSeconds() {
            return Duration.between(first, last).toMillis() / 1000.0;
        }
    }

    /**
     * Wear often accelerates: the worse a bearing is, the faster it deteriorates. Vibration is therefore
     * also described by a constant growth rate, and whichever description holds for longer is used.
     *
     * @param linear lines over ever shorter stretches, all ending now; longest first
     * @param growth the same for the logarithm of the values; empty if growth makes no sense for the metric
     */
    public Optional<ForecastResponse> forecast(Metric metric, List<Trend> linear, List<Trend> growth,
                                               MetricLimits limits) {
        Trend line = longestStraight(linear, metric.getMinDeviation());
        Trend curve = growth.isEmpty() ? null
                // A small change of a logarithm is the relative change of the value.
                : longestStraight(growth, metric.getMinDeviation() / Math.exp(growth.getFirst().value()));
        if (curve != null && curve.slopePerSecond() > 0 && (line == null || describesBetter(curve, line))) {
            return accelerating(curve, limits);
        }
        return line == null ? Optional.empty() : linear(line, limits);
    }

    /**
     * A machine that ran well for ten minutes and has been heating up for five is not described by one
     * line over fifteen. The longest stretch that really is straight is used: there, readings scatter
     * around the line no more than they scatter between neighbours. If even the shortest stretch bends,
     * there is no forecast.
     */
    private Trend longestStraight(List<Trend> candidates, double minDeviation) {
        for (Trend trend : candidates) {
            if (trend.readings() >= properties.getTrendMinReadings()
                    && trend.spanSeconds() >= properties.getTrendMinSpanSeconds()) {
                double noise = Math.max(trend.noiseVariance(), minDeviation * minDeviation);
                // Both variances are estimates; the fewer readings, the more they may differ by chance.
                double tolerance = 1 + 4 / Math.sqrt(trend.readings());
                if (trend.residualVariance() <= noise * tolerance) {
                    return trend;
                }
            }
        }
        return null;
    }

    private static boolean describesBetter(Trend curve, Trend line) {
        if (curve.readings() != line.readings()) {
            return curve.readings() > line.readings();
        }
        return curve.fit() > line.fit();
    }

    private Optional<ForecastResponse> linear(Trend trend, MetricLimits limits) {
        Double limit = trend.slopePerSecond() > 0 ? limits.max() : limits.min();
        if (limit == null || !limits.allows(trend.value())) {
            return Optional.empty();
        }
        return reach(trend, limit).map(time -> new ForecastResponse(limit, trend.value(), trend.slopePerSecond() * 60,
                false, trend.fit(), time.expected(), time.earliest(), time.latest()));
    }

    private Optional<ForecastResponse> accelerating(Trend trend, MetricLimits limits) {
        double value = Math.exp(trend.value());
        Double limit = limits.max();
        if (limit == null || limit <= 0 || !limits.allows(value)) {
            return Optional.empty();
        }
        return reach(trend, Math.log(limit)).map(time -> new ForecastResponse(limit, value,
                trend.slopePerSecond() * value * 60, true, trend.fit(), time.expected(), time.earliest(), time.latest()));
    }

    private record Arrival(Instant expected, Instant earliest, Instant latest) {
    }

    private Optional<Arrival> reach(Trend trend, double limit) {
        double slope = trend.slopePerSecond();
        if (slope == 0 || trend.fit() < properties.getTrendMinFit()) {
            return Optional.empty();
        }
        double seconds = (limit - trend.value()) / slope;
        if (seconds > trend.spanSeconds() * properties.getTrendMaxExtrapolation()) {
            return Optional.empty();
        }
        // Standard error of a single future reading: it grows with the distance from the observed data.
        double distance = trend.secondsFromCentre() + seconds;
        double readingError = Math.sqrt(trend.residualVariance()
                * (1 + 1.0 / trend.readings() + distance * distance / trend.timeSpread()));
        double margin = RANGE_ERRORS * readingError / Math.abs(slope);
        return Optional.of(new Arrival(after(trend.last(), seconds),
                after(trend.last(), Math.max(0, seconds - margin)), after(trend.last(), seconds + margin)));
    }

    private static Instant after(Instant start, double seconds) {
        return start.plusMillis(Math.round(seconds * 1000));
    }
}
