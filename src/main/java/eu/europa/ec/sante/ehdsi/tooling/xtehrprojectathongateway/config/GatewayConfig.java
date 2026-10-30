package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Locale;

@Configuration
public class GatewayConfig {

    @Bean
    public GatewayMode gatewayMode(
            @Value("${gateway.mode:initiating}") final String mode
    ) {
        return GatewayMode.valueOf(
                mode.toUpperCase(Locale.ROOT)
        );
    }
}
