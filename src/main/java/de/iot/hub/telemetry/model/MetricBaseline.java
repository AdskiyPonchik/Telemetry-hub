package de.iot.hub.telemetry.model;

import jakarta.persistence.*;
import java.io.Serializable;
import java.time.Instant;
import lombok.*;

/** What is normal for one metric of one sensor, learned from its own readings. */
@Entity
@Table(name = "metric_baselines")
@IdClass(MetricBaseline.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class MetricBaseline {
    @Id
    private String sensorId;
    @Id
    @Enumerated(EnumType.STRING)
    private Metric metric;

    private long sampleCount;
    private double mean;
    private double variance;
    private Instant updatedAt;

    public record Key(String sensorId, Metric metric) implements Serializable {
    }
}
