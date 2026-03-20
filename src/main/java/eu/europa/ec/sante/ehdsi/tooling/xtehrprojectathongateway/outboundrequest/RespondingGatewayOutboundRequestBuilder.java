package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.UpstreamAuthProperties;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.LookupService;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Collections;
import java.util.Optional;

@Component
@ConditionalOnProperty(name = "gateway.mode", havingValue = "responding")
public class RespondingGatewayOutboundRequestBuilder implements OutboundRequestBuilder {
    private static final Logger LOGGER = LoggerFactory.getLogger(RespondingGatewayOutboundRequestBuilder.class);
    private final LookupService<String> lookupService;
    private final UpstreamAuthProperties upstreamAuthProperties;

    public RespondingGatewayOutboundRequestBuilder(final LookupService<String> lookupService, final UpstreamAuthProperties upstreamAuthProperties) {
        this.lookupService = lookupService;
        this.upstreamAuthProperties = upstreamAuthProperties;
    }

    @Override
    public Optional<PreparedRequest> build(final OutboundRequestContext outboundRequestContext) {
        final String basePath;
        if (outboundRequestContext.addressingMode() == AddressingMode.RETRIEVE_LOCATION_URL) {
            basePath = outboundRequestContext.retrieveUrl().orElseThrow(() -> new IllegalStateException("Retrieve location url is empty"));
        } else if (outboundRequestContext.addressingMode() == AddressingMode.RETRIEVE_LOCATION_UID) {
            final Optional<String> lookupResult = lookupService.lookup(outboundRequestContext);
            LOGGER.info("Lookup result [{}]", lookupResult);
            basePath = lookupResult.orElseThrow(() -> new IllegalStateException("Lookup result not found"));
        } else {
            throw new UnsupportedOperationException("Unsupported AddressingMode [" + outboundRequestContext.addressingMode() + "]");
        }

        final String baseUrl = basePath.contains("://") ? basePath : "https://" + basePath;
        final UriComponentsBuilder uriBuilder = UriComponentsBuilder
                .fromUriString(baseUrl);

        uriBuilder.pathSegment("studies", outboundRequestContext.studyUid());

        outboundRequestContext.seriesUid().ifPresent(seriesUid ->
                uriBuilder.pathSegment("series", seriesUid)
        );
        outboundRequestContext.instanceUid().ifPresent(instanceUid ->
                uriBuilder.pathSegment("instances", instanceUid)
        );

        final URI targetUri = uriBuilder.build().encode().toUri();

        final HttpHeaders externalAuth = new HttpHeaders();
        upstreamAuthProperties.apply(externalAuth);

        return Optional.of(
                PreparedRequest.get(
                        targetUri,
                        buildHeaders(outboundRequestContext.request(), externalAuth)
                )
        );
    }

    private HttpHeaders buildHeaders(final HttpServletRequest servletRequest, final HttpHeaders additionalHeaders) {
        final HttpHeaders headers = new HttpHeaders();

        Collections.list(servletRequest.getHeaderNames())
                .forEach(name -> Collections.list(servletRequest.getHeaders(name))
                        .forEach(value -> headers.add(name, value)));

        headers.addAll(additionalHeaders);

        return headers;
    }
}
