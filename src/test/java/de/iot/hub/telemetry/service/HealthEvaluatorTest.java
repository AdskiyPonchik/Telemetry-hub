package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.dto.ForecastResponse;
import de.iot.hub.telemetry.dto.SensorHealthResponse.MetricHealth;
import de.iot.hub.telemetry.dto.SensorHealthResponse.Reason;
import de.iot.hub.telemetry.dto.SensorHealthResponse.ReasonCode;
import de.iot.hub.telemetry.dto.SensorHealthResponse.State;
import de.iot.hub.telemetry.model.Metric;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HealthEvaluatorTest {
    private static final Instant NOW = Instant.parse("2026-12-22T12:00:00Z");
    private final HealthEvaluator evaluator = new HealthEvaluator();

    private MetricHealth temperature(double value, boolean anomalous, Integer minutesToLimit) {
        ForecastResponse forecast = minutesToLimit == null ? null : new ForecastResponse(80, 70, 1, false, 0.9,
                NOW.plusSeconds(minutesToLimit * 60L), NOW, NOW.plusSeconds(minutesToLimit * 120L));
        return new MetricHealth(Metric.TEMPERATURE, value, 45.0, 1.0, 0, 100, null, 80.0, anomalous, forecast);
    }

    private HealthEvaluator.Health evaluate(MetricHealth metric) {
        return evaluator.evaluate(List.of(metric), false, false, false, NOW);
    }

    @Test
    void healthySensorKeepsAllPoints() {
        var health = evaluate(temperature(45, false, null));
        assertEquals(State.HEALTHY, health.state());
        assertEquals(100, health.score());
        assertTrue(health.reasons().isEmpty());
    }

    @Test
    void nearForecastWeighsMoreThanADistantOne() {
        var soon = evaluate(temperature(75, false, 5));
        var later = evaluate(temperature(60, false, 40));
        assertEquals(State.WARNING, soon.state());
        assertEquals(State.WARNING, later.state());
        assertTrue(soon.score() < later.score());
    }

    @Test
    void oneCauseIsChargedOncePerMetric() {
        var health = evaluate(temperature(85, true, 5));
        assertEquals(State.CRITICAL, health.state());
        assertEquals(List.of(new Reason(ReasonCode.LIMIT_EXCEEDED, Metric.TEMPERATURE, 40)), health.reasons());
    }

    @Test
    void activeIncidentStaysCriticalAfterTheValueReturnsToNormal() {
        var health = evaluator.evaluate(List.of(temperature(45, false, null)), true, false, false, NOW);
        assertEquals(State.CRITICAL, health.state());
        assertEquals(70, health.score());
    }

    @Test
    void offlineSensorHasNoScoreAndLearningIsReported() {
        var offline = evaluator.evaluate(List.of(temperature(85, true, null)), true, true, false, NOW);
        assertEquals(State.OFFLINE, offline.state());
        assertNull(offline.score());
        assertEquals(State.LEARNING,
                evaluator.evaluate(List.of(temperature(45, false, null)), false, false, true, NOW).state());
    }
}
