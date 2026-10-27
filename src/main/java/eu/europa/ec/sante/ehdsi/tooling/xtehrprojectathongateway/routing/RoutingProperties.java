package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Map;

@ConfigurationProperties(prefix = "gateway.routing")
public record RoutingProperties(
        String localCommunityId,
        Map<String, String> communities,
        Map<String, Location> locations
) {
    public record Location(
            String homeCommunityId,
            String endpoint
    ) {}
}
