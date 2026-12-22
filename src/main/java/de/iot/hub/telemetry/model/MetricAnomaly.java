package de.iot.hub.telemetry.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.*;

/** An episode of readings that were unusual for this sensor, even if every fixed limit was respected. */
@Entity
@Table(name = "metric_anomalies")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MetricAnomaly {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String sensorId;
    @Enumerated(EnumType.STRING)
    private Metric metric;
    private Instant startedAt;
    private Instant endedAt;
    private double expectedValue;
    private double expectedDeviation;
    private double peakValue;
    private double peakScore;
    private int unusualReadings;
    private int calmReadings;
}
