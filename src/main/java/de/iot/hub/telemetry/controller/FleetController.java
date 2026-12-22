package de.iot.hub.telemetry.controller;

import de.iot.hub.telemetry.dto.AnomalyResponse;
import de.iot.hub.telemetry.dto.FleetResponse;
import de.iot.hub.telemetry.dto.MetricSeriesResponse;
import de.iot.hub.telemetry.dto.SensorHealthResponse;
import de.iot.hub.telemetry.model.Metric;
import de.iot.hub.telemetry.service.FleetService;
import de.iot.hub.telemetry.service.LiveStreamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "Fleet", description = "Health, forecasts, anomalies and live readings of all sensors")
public class FleetController {
    private final FleetService fleet;
    private final LiveStreamService liveStream;

    @GetMapping("/fleet")
    @Operation(summary = "Condition of every sensor", description = "Most urgent first, with the reasons behind each score")
    public FleetResponse getFleet() {
        return fleet.getFleet();
    }

    @GetMapping("/fleet/{sensorId}")
    @Operation(summary = "Condition of one sensor", description = "Returns 404 for a sensor that never reported")
    public SensorHealthResponse getSensor(@PathVariable String sensorId) {
        return fleet.getSensor(sensorId);
    }

    @GetMapping("/fleet/{sensorId}/series")
    @Operation(summary = "History of one metric", description = "Averaged into equal time buckets with minimum and maximum")
    public MetricSeriesResponse getSeries(@PathVariable String sensorId, @RequestParam Metric metric,
                                          @RequestParam(defaultValue = "60") @Min(1) @Max(43_200) int minutes,
                                          @RequestParam(defaultValue = "120") @Min(10) @Max(500) int points) {
        return fleet.getSeries(sensorId, metric, minutes, points);
    }

    @GetMapping("/anomalies")
    @Operation(summary = "Anomaly episodes", description = "Newest first; all sensors unless sensorId is given")
    public List<AnomalyResponse> getAnomalies(@RequestParam(required = false) String sensorId,
                                              @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit) {
        return fleet.getAnomalies(sensorId, limit);
    }

    @GetMapping(path = "/live", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Operation(summary = "Live readings", description = "Server-Sent Events; one 'reading' event per stored measurement")
    public SseEmitter live() {
        return liveStream.subscribe();
    }
}
