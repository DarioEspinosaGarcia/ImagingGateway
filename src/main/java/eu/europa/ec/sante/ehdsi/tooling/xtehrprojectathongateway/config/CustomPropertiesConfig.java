package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing.RoutingProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({
        UpstreamAuthProperties.class,
        RoutingProperties.class
})
public class CustomPropertiesConfig {
}
