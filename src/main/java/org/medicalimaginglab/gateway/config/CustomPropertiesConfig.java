package org.medicalimaginglab.gateway.config;

import org.medicalimaginglab.gateway.routing.RoutingProperties;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({
        UpstreamAuthProperties.class,
        RoutingProperties.class
})
public class CustomPropertiesConfig {
}
