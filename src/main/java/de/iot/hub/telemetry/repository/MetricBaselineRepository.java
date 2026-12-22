package de.iot.hub.telemetry.repository;

import de.iot.hub.telemetry.model.MetricBaseline;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MetricBaselineRepository extends JpaRepository<MetricBaseline, MetricBaseline.Key> {
    List<MetricBaseline> findBySensorId(String sensorId);
}
