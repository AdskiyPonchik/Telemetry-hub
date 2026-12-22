package de.iot.hub.telemetry.repository;

import de.iot.hub.telemetry.model.DeviceKey;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DeviceKeyRepository extends JpaRepository<DeviceKey, Long> {
    Optional<DeviceKey> findByKeyHashAndRevokedAtIsNull(String keyHash);

    List<DeviceKey> findAllByOrderByIdDesc();
}
