package de.iot.hub.telemetry.model;

import jakarta.persistence.*;
import java.time.Instant;
import lombok.*;

@Entity
@Table(name = "device_keys")
@Getter
@Setter
@NoArgsConstructor
public class DeviceKey {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false)
    private String sensorId;
    @Column(nullable = false, unique = true, length = 64)
    private String keyHash;
    @Column(nullable = false)
    private Instant createdAt;
    private Instant revokedAt;
}
