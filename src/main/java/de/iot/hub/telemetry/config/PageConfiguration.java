package de.iot.hub.telemetry.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** Short addresses for the operator page in {@code static/fleet}. */
@Configuration(proxyBeanMethods = false)
public class PageConfiguration implements WebMvcConfigurer {
    @Override
    public void addViewControllers(ViewControllerRegistry registry) {
        for (String address : new String[]{"/", "/fleet", "/fleet/"}) {
            registry.addRedirectViewController(address, "/fleet/index.html");
        }
    }
}
