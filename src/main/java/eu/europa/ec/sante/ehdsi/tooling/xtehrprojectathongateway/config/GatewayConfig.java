package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class GatewayConfig {

    @Bean
    public GatewayMode gatewayMode(@Value("${gateway.mode:initiating}") final String mode) {
        final GatewayMode gatewayMode = GatewayMode.valueOf(mode.toUpperCase());
        // validation is implicit, valueOf throws IllegalArgumentException for invalid values which bubbles up in spring boot
        return gatewayMode;
    }

    @Bean
    public AddressingMode addressingMode(@Value("${gateway.addressing_mode:RETRIEVE_LOCATION_URL}") final String mode) {
        final AddressingMode addressingMode = AddressingMode.valueOf(mode.toUpperCase());
        // validation is implicit, valueOf throws IllegalArgumentException for invalid values which bubbles up in spring boot
        return addressingMode;
    }
}