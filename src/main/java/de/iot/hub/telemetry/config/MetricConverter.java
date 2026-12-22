package de.iot.hub.telemetry.config;

import de.iot.hub.telemetry.model.Metric;
import java.util.Locale;
import org.springframework.core.convert.converter.Converter;
import org.springframework.stereotype.Component;

/** Lets URLs spell metrics like the JSON fields of a reading: {@code ?metric=temperature}. */
@Component
public class MetricConverter implements Converter<String, Metric> {
    @Override
    public Metric convert(String source) {
        return Metric.valueOf(source.trim().toUpperCase(Locale.ROOT));
    }
}
