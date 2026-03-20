package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.UpstreamErrorException;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.OutboundRequestBuilder;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.PreparedRequest;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;
import reactor.netty.http.client.HttpClient;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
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
        webClient = webClientBuilder
                .clientConnector(new ReactorClientHttpConnector(
                        HttpClient.create()
                                .compress(false)
                                .responseTimeout(Duration.ofSeconds(300))
                ))
                .build();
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
            final HttpServletRequest request,
            final HttpServletResponse httpServletResponse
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
            final ResponseEntity<Flux<DataBuffer>> entity = webClient
                    .method(outboundRequest.method())
                    .uri(outboundRequest.uri())
                    .headers(h -> h.addAll(outboundRequest.headers()))
                    .body(outboundRequest.bodyOrEmpty())
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, response ->
                            response.bodyToMono(byte[].class)
                                    .defaultIfEmpty(new byte[0])
                                    .flatMap(body -> Mono.error(
                                            new UpstreamErrorException(response.statusCode(), null, body)
                                    ))
                    )
                    .toEntityFlux(DataBuffer.class)
                    .block();

            if (entity == null || entity.getBody() == null) {
                throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No response from target");
            }

            // Set content-type directly on servlet response — bypasses converter negotiation
            if (entity.getHeaders().getContentType() != null) {
                httpServletResponse.setContentType(entity.getHeaders().getContentType().toString());
            }

            // Build headers WITHOUT content-type, content-length
            final HttpHeaders responseHeaders = new HttpHeaders();
            entity.getHeaders().forEach((key, values) -> {
                if (!key.equalsIgnoreCase(HttpHeaders.TRANSFER_ENCODING)
                        && !key.equalsIgnoreCase(HttpHeaders.CONTENT_TYPE)
                        && !key.equalsIgnoreCase(HttpHeaders.CONTENT_LENGTH)) {
                    responseHeaders.put(key, values);
                }
            });

            final Flux<DataBuffer> bodyFlux = entity.getBody();

            final StreamingResponseBody stream = outputStream -> {
                bodyFlux
                        .publishOn(Schedulers.boundedElastic())
                        .doOnNext(dataBuffer -> {
                            try {
                                final byte[] bytes = new byte[dataBuffer.readableByteCount()];
                                dataBuffer.read(bytes);
                                outputStream.write(bytes);
                                outputStream.flush();
                            } catch (final IOException e) {
                                throw new RuntimeException("Streaming write error", e);
                            } finally {
                                DataBufferUtils.release(dataBuffer);
                            }
                        })
                        .doOnError(error -> LOGGER.error("Upstream streaming failed", error))
                        .blockLast();
            };

            return ResponseEntity.status(entity.getStatusCode())
                    .headers(responseHeaders)
                    .body(stream);

        } catch (final UpstreamErrorException e) {
            LOGGER.warn("Upstream returned error [{}]: {}", e.status(),
                    new String(e.body(), StandardCharsets.UTF_8));

            return ResponseEntity.status(e.status())
                    .body(outputStream -> {
                        outputStream.write(e.body());
                        outputStream.flush();
                    });
        }
    }
}
