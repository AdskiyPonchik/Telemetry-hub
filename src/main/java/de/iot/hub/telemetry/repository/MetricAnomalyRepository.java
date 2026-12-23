package de.iot.hub.telemetry.repository;

import de.iot.hub.telemetry.model.MetricAnomaly;
import java.time.Instant;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MetricAnomalyRepository extends JpaRepository<MetricAnomaly, Long> {
    List<MetricAnomaly> findBySensorIdAndEndedAtIsNull(String sensorId);

    List<MetricAnomaly> findByEndedAtIsNull();

    List<MetricAnomaly> findAllByOrderByIdDesc(Limit limit);

    List<MetricAnomaly> findBySensorIdOrderByIdDesc(String sensorId, Limit limit);

    @Modifying
    @Query("DELETE FROM MetricAnomaly a WHERE a.sensorId = :sensorId AND a.endedAt < :cutoff")
    int deleteEndedOlderThan(@Param("sensorId") String sensorId, @Param("cutoff") Instant cutoff);
}
