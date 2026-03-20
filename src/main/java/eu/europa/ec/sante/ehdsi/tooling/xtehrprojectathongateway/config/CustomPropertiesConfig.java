package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({
        UpstreamAuthProperties.class
})
public class CustomPropertiesConfig {
}
