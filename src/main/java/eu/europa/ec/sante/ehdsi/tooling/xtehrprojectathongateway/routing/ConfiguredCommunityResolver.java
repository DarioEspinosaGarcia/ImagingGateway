
package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Map;

@Service
public class ConfiguredCommunityResolver implements CommunityResolver {

    private final Map<String, String> communities;

    public ConfiguredCommunityResolver(
            final RoutingProperties properties
    ) {
        this.communities = properties.communities() == null
                ? Map.of()
                : Map.copyOf(properties.communities());
    }

    @Override
    public URI resolve(final String homeCommunityId) {

        final String endpoint = communities.get(homeCommunityId);

        if (endpoint == null || endpoint.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Unknown homeCommunityId"
            );
        }

        final URI uri;

        try {
            uri = URI.create(endpoint);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Invalid configured community endpoint",
                    e
            );
        }

        if (uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null
                || (!"http".equalsIgnoreCase(uri.getScheme())
                    && !"https".equalsIgnoreCase(uri.getScheme()))) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Invalid configured community endpoint"
            );
        }

        return uri;
    }
}
