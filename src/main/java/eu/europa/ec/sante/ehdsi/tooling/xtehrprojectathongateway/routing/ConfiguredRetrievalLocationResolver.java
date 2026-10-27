package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Map;
import java.util.Optional;

@Service
public class ConfiguredRetrievalLocationResolver
        implements RetrievalLocationResolver {

    private final String localCommunityId;
    private final Map<String, RoutingProperties.Location> locations;

    public ConfiguredRetrievalLocationResolver(
            final RoutingProperties properties
    ) {
        this.localCommunityId = properties.localCommunityId();

        this.locations = properties.locations() == null
                ? Map.of()
                : Map.copyOf(properties.locations());
    }

    @Override
    public URI resolve(
            final String homeCommunityId,
            final String retrieveLocationUid,
            final Optional<String> retrieveUrl
    ) {

        // The RIG must serve its configured community.
        if (localCommunityId == null
                || !localCommunityId.equals(homeCommunityId)) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Community not served by this gateway"
            );
        }

        final RoutingProperties.Location location =
                locations.get(retrieveLocationUid);

        if (location == null
                || !homeCommunityId.equals(location.homeCommunityId())) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "RetrieveLocationUID not found in community"
            );
        }

        final URI registeredEndpoint =
                validateEndpoint(location.endpoint());

        // Type B: check the supplied RetrieveURL against
        // the endpoint registered for this location.
        if (retrieveUrl.isPresent()) {

            final URI suppliedEndpoint =
                    validateEndpoint(retrieveUrl.get());

            if (!normalize(registeredEndpoint)
                    .equals(normalize(suppliedEndpoint))) {
                throw new ResponseStatusException(
                        HttpStatus.FORBIDDEN,
                        "RetrieveURL is not authorized for this location"
                );
            }
        }

        // Type A: use the registered endpoint.
        // Type B: use the verified registered endpoint.
        return registeredEndpoint;
    }

    private URI validateEndpoint(final String raw) {

        final URI uri;

        try {
            uri = URI.create(raw.strip());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid retrieval endpoint",
                    e
            );
        }

        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawQuery() != null
                || uri.getRawFragment() != null) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Retrieval endpoint must be an absolute HTTPS URL"
            );
        }

        return uri;
    }

    private String normalize(final URI uri) {
        return uri.normalize()
                .toASCIIString()
                .replaceAll("/+$", "");
    }
}
