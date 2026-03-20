package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.UpstreamErrorException;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.OutboundRequestBuilder;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.PreparedRequest;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import reactor.core.publisher.Mono;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

@RestController
@RequestMapping(value = {"/wado", "/wado-rs"})
public class WadoRestController {

    private static final Logger LOGGER = LoggerFactory.getLogger(WadoRestController.class);

    private final GatewayMode gatewayMode;
    private final AddressingMode addressingMode;
    private final OutboundRequestBuilder outboundRequestBuilder;
    private final WebClient webClient;

    public WadoRestController(final GatewayMode gatewayMode,
                              final AddressingMode addressingMode,
                              final OutboundRequestBuilder outboundRequestBuilder,
                              final WebClient.Builder webClientBuilder) {
        this.gatewayMode = gatewayMode;
        this.addressingMode = addressingMode;
        this.outboundRequestBuilder = outboundRequestBuilder;
        this.webClient = webClientBuilder.build();
    }

    @GetMapping(value = {
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}",
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}/series/{seriesUid}",
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}/series/{seriesUid}/instances/{instanceUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}/instances/{instanceUid}"
    })
    public ResponseEntity<StreamingResponseBody> dispatch(
            @PathVariable final String homeCommunityId,
            @PathVariable final Optional<String> retrieveLocationUid,
            @PathVariable final String studyUid,
            @PathVariable final Optional<String> seriesUid,
            @PathVariable final Optional<String> instanceUid,
            @RequestParam(name = "RetrieveUrl", required = false) final Optional<String> retrieveUrl,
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

        LOGGER.info("Outbound WADO request [{}]", outboundRequest);

        try {
            final ClientResponse clientResponse = webClient
                    .method(outboundRequest.method())
                    .uri(outboundRequest.uri())
                    .headers(h -> h.addAll(outboundRequest.headers()))
                    .body(outboundRequest.bodyOrEmpty())
                    .exchangeToMono(response -> {
                        if (response.statusCode().isError()) {
                            final HttpHeaders headers = extractHeaders(response);
                            return response.bodyToMono(byte[].class)
                                    .defaultIfEmpty(new byte[0])
                                    .flatMap(body -> Mono.error(
                                            new UpstreamErrorException(response.statusCode(), headers, body)
                                    ));
                        }
                        return Mono.just(response);
                    })
                    .block();

            if (clientResponse == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No response from target");
            }

            final HttpHeaders responseHeaders = extractHeaders(clientResponse);

            final StreamingResponseBody stream = outputStream -> {

                webClient
                        .method(outboundRequest.method())
                        .uri(outboundRequest.uri())
                        .headers(h -> h.addAll(outboundRequest.headers()))
                        .body(outboundRequest.bodyOrEmpty())
                        .retrieve()
                        .bodyToFlux(DataBuffer.class)
                        .doOnNext(dataBuffer -> {
                            try {
                                byte[] bytes = new byte[dataBuffer.readableByteCount()];
                                dataBuffer.read(bytes);
                                outputStream.write(bytes);
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            } finally {
                                DataBufferUtils.release(dataBuffer);
                            }
                        })
                        .blockLast();
            };

            return ResponseEntity
                    .status(clientResponse.statusCode())
                    .headers(responseHeaders)
                    .body(stream);

        } catch (final UpstreamErrorException e) {
            LOGGER.warn("Upstream returned error [{}]: {}", e.status(),
                    new String(e.body(), StandardCharsets.UTF_8));

            return ResponseEntity.status(e.status())
                    .body(outputStream -> outputStream.write(e.body()));
        }
    }

    private HttpHeaders extractHeaders(final ClientResponse response) {
        final HttpHeaders headers = new HttpHeaders();

        response.headers().asHttpHeaders().forEach((key, values) -> {
            if (!key.equalsIgnoreCase(HttpHeaders.TRANSFER_ENCODING)
                    && !key.equalsIgnoreCase(HttpHeaders.CONTENT_LENGTH)) {
                headers.put(key, values);
            }
        });

        response.headers().contentType().ifPresent(headers::setContentType);

        return headers;
    }
}