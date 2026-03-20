package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.http.HttpHeaders;

@ConfigurationProperties(prefix = "gateway.upstream.auth")
public record UpstreamAuthProperties(
        AuthType type,
        String username,
        String password,
        String token
) {
    private static final Logger LOGGER = LoggerFactory.getLogger(UpstreamAuthProperties.class);

    public enum AuthType {
        NONE, BASIC, BEARER
    }

    public UpstreamAuthProperties {
        if (type == null) {
            type = AuthType.NONE;
        }

        LOGGER.info("Upstream auth type [{}]", type);
    }

    public void apply(final HttpHeaders headers) {
        switch (type) {
            case BASIC -> headers.setBasicAuth(username, password);
            case BEARER -> headers.setBearerAuth(token);
            case NONE -> {
            }
        }
    }
}
