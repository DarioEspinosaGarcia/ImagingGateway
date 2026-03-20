package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.LookupService;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Optional;

@Component
@ConditionalOnProperty(name = "gateway.mode", havingValue = "initiating", matchIfMissing = true)
public class InitiatingGatewayOutboundRequestBuilder implements OutboundRequestBuilder {
    private static final Logger LOGGER = LoggerFactory.getLogger(InitiatingGatewayOutboundRequestBuilder.class);
    private final LookupService<String> lookupService;

    public InitiatingGatewayOutboundRequestBuilder(final LookupService<String> lookupService) {
        this.lookupService = lookupService;
    }

    @Override
    public Optional<PreparedRequest> build(final OutboundRequestContext outboundRequestContext) {
        final Optional<String> lookupResult = lookupService.lookup(outboundRequestContext);
        LOGGER.info("Lookup result [{}]", lookupResult);

        return lookupResult.map(sendingUriLookup -> {
            final String baseUrl = sendingUriLookup.contains("://") ? sendingUriLookup : "http://" + sendingUriLookup;
            final UriComponentsBuilder uriBuilder = UriComponentsBuilder
                    .fromUriString(baseUrl)
                    .pathSegment("homeCommunityId", outboundRequestContext.homeCommunityId());

            outboundRequestContext.retrieveLocationUid().ifPresent(retrieveLocationUid ->
                    uriBuilder.pathSegment("RetrieveLocationUID", retrieveLocationUid)
            );

            uriBuilder.pathSegment("studies", outboundRequestContext.studyUid());

            outboundRequestContext.seriesUid().ifPresent(seriesUid ->
                    uriBuilder.pathSegment("series", seriesUid)
            );
            outboundRequestContext.instanceUid().ifPresent(instanceUid ->
                    uriBuilder.pathSegment("instances", instanceUid)
            );
            outboundRequestContext.retrieveUrl().ifPresent(url ->
                    uriBuilder.queryParam("RetrieveUrl", url)
            );

            final URI uri = uriBuilder.build().encode().toUri();

            return PreparedRequest.get(uri);
        });
    }
}
