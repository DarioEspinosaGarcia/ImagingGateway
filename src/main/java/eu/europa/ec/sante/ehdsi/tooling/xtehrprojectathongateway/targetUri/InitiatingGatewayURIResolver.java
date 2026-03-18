package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.targetUri;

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
@ConditionalOnProperty(name = "gateway.mode", havingValue = "initiating", matchIfMissing = true)
public class InitiatingGatewayURIResolver implements URIResolver {
    private static final Logger LOGGER = LoggerFactory.getLogger(InitiatingGatewayURIResolver.class);
    private final LookupService<String> lookupService;

    public InitiatingGatewayURIResolver(final LookupService<String> lookupService) {
        this.lookupService = lookupService;
    }

    @Override
    public Optional<URI> resolve(final LookupContext lookupContext) {
        final Optional<String> lookupResult = lookupService.lookup(lookupContext);
        LOGGER.info("Lookup result [{}]", lookupResult);

        return lookupResult.map(sendingUriLookup -> {
            final String baseUrl = sendingUriLookup.contains("://") ? sendingUriLookup : "https://" + sendingUriLookup;
            final UriComponentsBuilder uriBuilder = UriComponentsBuilder
                    .fromUriString(baseUrl)
                    .pathSegment("homeCommunityId", lookupContext.homeCommunityId());

            lookupContext.retrieveLocationUid().ifPresent(retrieveLocationUid ->
                    uriBuilder.pathSegment("RetrieveLocationUID", retrieveLocationUid)
            );

            uriBuilder.pathSegment("studies", lookupContext.studyUid());

            lookupContext.seriesUid().ifPresent(seriesUid ->
                    uriBuilder.pathSegment("series", seriesUid)
            );
            lookupContext.instanceUid().ifPresent(instanceUid ->
                    uriBuilder.pathSegment("instances", instanceUid)
            );
            lookupContext.retrieveUrl().ifPresent(url ->
                    uriBuilder.queryParam("RetrieveUrl", url)
            );

            return uriBuilder.build().encode().toUri();
        });
    }
}
