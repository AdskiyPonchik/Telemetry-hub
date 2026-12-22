package de.iot.hub.telemetry.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {
    public static final String DEVICE_KEY = "deviceKey";

    @Bean
    public OpenAPI telemetryOpenApi() {
        return new OpenAPI()
                .components(new Components().addSecuritySchemes(DEVICE_KEY, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.HEADER).name("X-API-Key")))
                .info(new Info()
                .title("Telemetry Hub API")
                .description("Industrial IoT telemetry ingestion with per-sensor event UUID deduplication, threshold-based status evaluation, persistent temperature incidents, analytics, learned baselines, anomaly episodes and limit forecasts")
                .version("v1"));
    }
}
