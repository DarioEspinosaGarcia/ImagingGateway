package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.GatewayRedirectPolicy;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.WadoRedirectExecutor;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.OutboundRequestBuilder;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.PreparedRequest;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping(value = {"/wado", "/wado-rs"})
public class WadoStreamingProxyController {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(WadoStreamingProxyController.class);

    private static final Set<String> HOP_BY_HOP = Set.of(
            "connection",
            "keep-alive",
            "transfer-encoding",
            "te",
            "trailer",
            "upgrade",
            "proxy-authorization",
            "proxy-authenticate"
    );

    private final WadoRedirectExecutor redirectExecutor;
    private final GatewayMode gatewayMode;
    private final AddressingMode addressingMode;
    private final OutboundRequestBuilder outboundRequestBuilder;

    public WadoStreamingProxyController(
            final RestClient.Builder builder,
            final HttpComponentsClientHttpRequestFactory outboundRequestFactory,
            final GatewayMode gatewayMode,
            final AddressingMode addressingMode,
            final OutboundRequestBuilder outboundRequestBuilder,
            final GatewayRedirectPolicy redirectPolicy
    ) {
        this.redirectExecutor = new WadoRedirectExecutor(
                builder.requestFactory(outboundRequestFactory).build(),
                redirectPolicy
        );

        this.gatewayMode = gatewayMode;
        this.addressingMode = addressingMode;
        this.outboundRequestBuilder = outboundRequestBuilder;
    }

    @GetMapping(value = {
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}",
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}/series/{seriesUid}",
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}/series/{seriesUid}/instances/{instanceUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}/instances/{instanceUid}"
    })
    public ResponseEntity<StreamingResponseBody> stream(
            @PathVariable final String homeCommunityId,
            @PathVariable final Optional<String> retrieveLocationUid,
            @PathVariable final String studyUid,
            @PathVariable final Optional<String> seriesUid,
            @PathVariable final Optional<String> instanceUid,
            @RequestParam(name = "RetrieveURL", required = false)
                final Optional<String> retrieveUrl,
            @RequestHeader final HttpHeaders incomingHeaders,
            final HttpServletRequest request
    ) {

        // 1. Build the outbound XC-WADO request context.
        final OutboundRequestContext context =
                new OutboundRequestContext(
                        gatewayMode,
                        addressingMode,
                        homeCommunityId,
                        retrieveLocationUid,
                        studyUid,
                        seriesUid,
                        instanceUid,
                        retrieveUrl,
                        request
                );

        // 2. Resolve the downstream gateway or IDS endpoint.
        final PreparedRequest outboundRequest =
                outboundRequestBuilder.build(context)
                        .orElseThrow(() ->
                                new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY,
                                        "Unable to resolve target URI"
                                )
                        );

        // 3. Enforce HTTPS for the initial outbound request.
        if (!"https".equalsIgnoreCase(
                outboundRequest.uri().getScheme())) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Outbound WADO requests must use HTTPS"
            );
        }

        LOGGER.info(
                "Outbound streaming WADO request mode={} method={}",
                gatewayMode,
                outboundRequest.method()
        );

        // 4. Execute the request.
        // Conventional redirects are followed by WadoRedirectExecutor.
        // Valid Gateway Bypass redirects are returned to the caller.
        return redirectExecutor.execute(
                outboundRequest,
                (req, res) -> {

                    final HttpHeaders filtered = new HttpHeaders();

                    res.getHeaders().forEach((name, values) -> {
                        if (!HOP_BY_HOP.contains(
                                name.toLowerCase(Locale.ROOT))) {
                            filtered.addAll(name, values);
                        }
                    });

                    LOGGER.info(
                            "wado_upstream_response mode={} status={}",
                            gatewayMode,
                            res.getStatusCode().value()
                    );

                    // 5. Only a validated Gateway Bypass HTTP 307
                    // reaches this branch.
                    if (res.getStatusCode().value() == 307) {
                        try {
                            filtered.remove(HttpHeaders.CONTENT_TYPE);
                            filtered.setContentLength(0);

                            return ResponseEntity.status(
                                            res.getStatusCode())
                                    .headers(filtered)
                                    .<StreamingResponseBody>build();

                        } finally {
                            res.close();
                        }
                    }

                    // 6. Stream the DICOM payload without buffering
                    // the complete response in gateway memory.
                    final StreamingResponseBody body = out -> {
                        try {
                            res.getBody().transferTo(out);
                        } finally {
                            res.close();
                        }
                    };

                    return ResponseEntity.status(
                                    res.getStatusCode())
                            .headers(filtered)
                            .body(body);
                }
        );
    }
}
