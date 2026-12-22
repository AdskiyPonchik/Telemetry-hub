package de.iot.hub.telemetry.dto;

import de.iot.hub.telemetry.model.Metric;
import java.time.Instant;
import java.util.List;

/** A metric's history reduced to equal time buckets; buckets without readings are left out. */
public record MetricSeriesResponse(String sensorId, Metric metric, Instant from, Instant to,
                                   long bucketSeconds, List<Bucket> buckets) {

    /** Minimum and maximum are kept so that a short spike survives the averaging. */
    public record Bucket(Instant start, double average, double min, double max, long readings) {
    }
}
