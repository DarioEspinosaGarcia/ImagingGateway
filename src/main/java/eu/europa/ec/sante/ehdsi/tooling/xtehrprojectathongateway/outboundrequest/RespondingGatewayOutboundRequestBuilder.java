package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.security.ConsumerBindingSigner;
import java.util.Collections;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.UpstreamAuthProperties;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing.RetrievalLocationResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

@Component
@ConditionalOnProperty(
        name = "gateway.mode",
        havingValue = "responding"
)
public class RespondingGatewayOutboundRequestBuilder
        implements OutboundRequestBuilder {

    private final RetrievalLocationResolver locationResolver;
    private final UpstreamAuthProperties upstreamAuthProperties;

    public RespondingGatewayOutboundRequestBuilder(
            final RetrievalLocationResolver locationResolver,
            final UpstreamAuthProperties upstreamAuthProperties
    ) {
        this.locationResolver = locationResolver;
        this.upstreamAuthProperties = upstreamAuthProperties;
    }

    @Override
    public Optional<PreparedRequest> build(
            final OutboundRequestContext context
    ) {
        final String locationUid = context.retrieveLocationUid()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "RetrieveLocationUID is required"
                ));

        final URI sourceEndpoint = locationResolver.resolve(
                context.homeCommunityId(),
                locationUid,
                context.retrieveUrl()
        );

        // RAD-107 does not include the XC-WADO location component.
        final UriComponentsBuilder builder =
                UriComponentsBuilder.fromUri(sourceEndpoint)
                        .pathSegment(
                                "studies",
                                encode(context.studyUid())
                        );

        context.seriesUid().ifPresent(uid ->
                builder.pathSegment("series", encode(uid))
        );

        context.instanceUid().ifPresent(uid ->
                builder.pathSegment("instances", encode(uid))
        );

        // Keep DICOMweb query parameters, but remove RetrieveURL.
        final String forwardedQuery =
                RequestForwarding.withoutRetrieveUrl(
                        context.request().getQueryString()
                );

        if (forwardedQuery != null) {
            builder.query(forwardedQuery);
        }

        final URI targetUri = builder.build(true).toUri();

        final HttpHeaders headers =
                RequestForwarding.copyDicomHeaders(context.request());
        
        var bindingValues = Collections.list(context.request().getHeaders(ConsumerBindingSigner.HEADER));

        if (bindingValues.size() > 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Multiple IDC binding headers are not allowed"
            );
        }

        if (!bindingValues.isEmpty()) {
            String binding = bindingValues.getFirst();

            if (binding.length() > 4096 || !binding.matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid IDC binding header");
            }

            headers.set(ConsumerBindingSigner.HEADER, binding);
        }        
                
        upstreamAuthProperties.apply(headers);

        return Optional.of(
                PreparedRequest.get(targetUri, headers)
        );
    }

    private String encode(final String value) {
        return UriUtils.encodePathSegment(
                value,
                StandardCharsets.UTF_8
        );
    }
}
