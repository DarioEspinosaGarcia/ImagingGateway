package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.security.ConsumerBindingSigner;
import org.springframework.http.HttpHeaders;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing.CommunityResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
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
        havingValue = "initiating",
        matchIfMissing = true
)
public class InitiatingGatewayOutboundRequestBuilder
        implements OutboundRequestBuilder {

    private final CommunityResolver communityResolver;
    private final ConsumerBindingSigner consumerBindingSigner;

    public InitiatingGatewayOutboundRequestBuilder(
        final CommunityResolver communityResolver,
        final ConsumerBindingSigner consumerBindingSigner
    ) {
        this.communityResolver = communityResolver;
        this.consumerBindingSigner = consumerBindingSigner;
    }

    @Override
    public Optional<PreparedRequest> build(
            final OutboundRequestContext context
    ) {
        final URI gatewayEndpoint =
                communityResolver.resolve(context.homeCommunityId());

        final String locationUid = context.retrieveLocationUid()
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "RetrieveLocationUID is required"
                ));

        final UriComponentsBuilder builder =
                UriComponentsBuilder.fromUri(gatewayEndpoint)
                        .pathSegment(
                                "homeCommunityId",
                                encode(context.homeCommunityId()),
                                "RetrieveLocationUID",
                                encode(locationUid),
                                "studies",
                                encode(context.studyUid())
                        );

        context.seriesUid().ifPresent(uid ->
                builder.pathSegment("series", encode(uid))
        );

        context.instanceUid().ifPresent(uid ->
                builder.pathSegment("instances", encode(uid))
        );

        // Preserve all original query parameters, including RetrieveURL.
        final String rawQuery = context.request().getQueryString();

        if (rawQuery != null && !rawQuery.isEmpty()) {
            builder.query(rawQuery);
        }

        final URI targetUri = builder.build(true).toUri();

        final HttpHeaders headers = RequestForwarding.copyDicomHeaders(context.request());

        headers.set(
            ConsumerBindingSigner.HEADER,
            consumerBindingSigner.issue(context, headers)
        );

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
