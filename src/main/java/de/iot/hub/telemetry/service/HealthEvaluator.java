package de.iot.hub.telemetry.service;

import de.iot.hub.telemetry.dto.SensorHealthResponse.MetricHealth;
import de.iot.hub.telemetry.dto.SensorHealthResponse.Reason;
import de.iot.hub.telemetry.dto.SensorHealthResponse.ReasonCode;
import de.iot.hub.telemetry.dto.SensorHealthResponse.State;
import de.iot.hub.telemetry.model.Metric;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Component;

/** Turns findings into a state and a score. Every lost point has a named reason. */
@Component
public class HealthEvaluator {
    static final int LIMIT_PENALTY = 40;
    static final int INCIDENT_PENALTY = 30;
    static final int UNUSUAL_PENALTY = 15;
    static final int SOON_PENALTY = 35;
    static final int LATER_PENALTY = 20;
    private static final Duration SOON = Duration.ofMinutes(15);

    public record Health(State state, Integer score, List<Reason> reasons) {
    }

    public Health evaluate(List<MetricHealth> metrics, boolean incidentActive, boolean offline,
                           boolean learning, Instant now) {
        if (offline) {
            return new Health(State.OFFLINE, null, List.of());
        }
        List<Reason> reasons = new ArrayList<>();
        if (incidentActive) {
            reasons.add(new Reason(ReasonCode.TEMPERATURE_INCIDENT, Metric.TEMPERATURE, INCIDENT_PENALTY));
        }
        for (MetricHealth metric : metrics) {
            // One cause is charged once per metric: the most serious finding replaces the weaker ones.
            if (!new MetricLimits(metric.min(), metric.max()).allows(metric.value())) {
                reasons.add(new Reason(ReasonCode.LIMIT_EXCEEDED, metric.metric(), LIMIT_PENALTY));
            } else if (metric.forecast() != null) {
                boolean soon = metric.forecast().expectedAt().isBefore(now.plus(SOON));
                reasons.add(new Reason(ReasonCode.LIMIT_FORECAST, metric.metric(), soon ? SOON_PENALTY : LATER_PENALTY));
            } else if (metric.anomalous()) {
                reasons.add(new Reason(ReasonCode.UNUSUAL_VALUE, metric.metric(), UNUSUAL_PENALTY));
            }
        }
        reasons.sort(Comparator.comparingInt(Reason::penalty).reversed());
        int score = Math.max(0, 100 - reasons.stream().mapToInt(Reason::penalty).sum());
        return new Health(state(reasons, learning), score, List.copyOf(reasons));
    }

    private static State state(List<Reason> reasons, boolean learning) {
        boolean critical = reasons.stream().anyMatch(reason -> reason.code() == ReasonCode.LIMIT_EXCEEDED
                || reason.code() == ReasonCode.TEMPERATURE_INCIDENT);
        if (critical) {
            return State.CRITICAL;
        }
        if (!reasons.isEmpty()) {
            return State.WARNING;
        }
        return learning ? State.LEARNING : State.HEALTHY;
    }
}
