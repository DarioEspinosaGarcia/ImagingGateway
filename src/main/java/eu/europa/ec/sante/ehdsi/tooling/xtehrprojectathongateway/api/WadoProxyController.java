package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.OutboundRequestBuilder;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.PreparedRequest;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping(value = {"/wado-no-stream", "/wado-rs-no-stream"})
public class WadoProxyController {
    private static final Logger LOGGER = LoggerFactory.getLogger(WadoProxyController.class);

    private static final Set<String> HOP_BY_HOP = Set.of(
            "connection", "keep-alive", "transfer-encoding",
            "te", "trailer", "upgrade", "proxy-authorization", "proxy-authenticate"
    );

    private final RestClient restClient;
    private final GatewayMode gatewayMode;
    private final AddressingMode addressingMode;
    private final OutboundRequestBuilder outboundRequestBuilder;

    public WadoProxyController(final RestClient.Builder builder, final HttpComponentsClientHttpRequestFactory outboundRequestFactory, final GatewayMode gatewayMode, final AddressingMode addressingMode, final OutboundRequestBuilder outboundRequestBuilder) {
        restClient = builder
                .requestFactory(outboundRequestFactory)
                .build();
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
    public ResponseEntity<byte[]> dispatch(
            @PathVariable final String homeCommunityId,
            @PathVariable final Optional<String> retrieveLocationUid,
            @PathVariable final String studyUid,
            @PathVariable final Optional<String> seriesUid,
            @PathVariable final Optional<String> instanceUid,
            @RequestParam(name = "RetrieveURL", required = false) final Optional<String> retrieveUrl,
            @RequestHeader final HttpHeaders incomingHeaders,
            final HttpServletRequest request
    ) {
        final OutboundRequestContext context = new OutboundRequestContext(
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

        final PreparedRequest outboundRequest = outboundRequestBuilder.build(context)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to resolve target URI"));
        
        if (!"https".equalsIgnoreCase(outboundRequest.uri().getScheme())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "Outbound WADO requests must use HTTPS"
            );
        }


        LOGGER.info("Outbound WADO request method={}",outboundRequest.method());

        return restClient
                .method(outboundRequest.method())
                .uri(outboundRequest.uri())
                .headers(h -> {
                    outboundRequest.headers().forEach((name, values) -> {
                        if (!"host".equalsIgnoreCase(name)) {
                            h.addAll(name, values);
                        }
                    });
                })
                .exchange((req, res) -> {
                    logExchange(req, res);

                    final HttpHeaders filtered = new HttpHeaders();

                    res.getHeaders().forEach((name, values) -> {
                        if (!HOP_BY_HOP.contains(name.toLowerCase())) {
                            filtered.addAll(name, values);
                        }
                    });

                    // D3: propagar la redireccion sin leer un cuerpo DICOM.
                    if (res.getStatusCode().value() == 307) {
                        filtered.remove(HttpHeaders.CONTENT_TYPE);
                        filtered.setContentLength(0);

                        return ResponseEntity.status(res.getStatusCode())
                                .headers(filtered)
                                .<byte[]>build();
                    }

                    // Para las demas respuestas, conservar la lectura del cuerpo.
                    final byte[] body = res.getBody().readAllBytes();

                    return ResponseEntity.status(res.getStatusCode())
                            .headers(filtered)
                            .body(body);
                });
    }
    
    private void logExchange(final HttpRequest req, final ClientHttpResponse res) throws IOException {
        LOGGER.info(">>> OUT >>> {} {}", req.getMethod(), req.getURI());
        LOGGER.info("<<< IN <<< {}", res.getStatusCode());
    }

}
