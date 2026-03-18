package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.targetUri;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.lookup.LookupContext;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.lookup.LookupService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Optional;

@Component
@ConditionalOnProperty(name = "gateway.mode", havingValue = "responding")
public class RespondingGatewayURIResolver implements URIResolver {
    private static final Logger LOGGER = LoggerFactory.getLogger(RespondingGatewayURIResolver.class);
    private final LookupService<String> lookupService;

    public RespondingGatewayURIResolver(final LookupService<String> lookupService) {
        this.lookupService = lookupService;
    }

    @Override
    public Optional<URI> resolve(final LookupContext lookupContext) {
        final String basePath;
        if (lookupContext.addressingMode() == AddressingMode.RETRIEVE_LOCATION_URL) {
            basePath = lookupContext.retrieveUrl().orElseThrow(() -> new IllegalStateException("Retrieve location url is empty"));
        } else if (lookupContext.addressingMode() == AddressingMode.RETRIEVE_LOCATION_UID) {
            final Optional<String> lookupResult = lookupService.lookup(lookupContext);
            LOGGER.info("Lookup result [{}]", lookupResult);
            basePath = lookupResult.orElseThrow(() -> new IllegalStateException("Lookup result not found"));
        } else {
            throw new UnsupportedOperationException("Unsupported AddressingMode [" + lookupContext.addressingMode() + "]");
        }

        final String baseUrl = basePath.contains("://") ? basePath : "https://" + basePath;
        final UriComponentsBuilder uriBuilder = UriComponentsBuilder
                .fromUriString(baseUrl);

        uriBuilder.pathSegment("studies", lookupContext.studyUid());

        lookupContext.seriesUid().ifPresent(seriesUid ->
                uriBuilder.pathSegment("series", seriesUid)
        );
        lookupContext.instanceUid().ifPresent(instanceUid ->
                uriBuilder.pathSegment("instances", instanceUid)
        );
        
        return Optional.of(uriBuilder.build().encode().toUri());
    }
}
