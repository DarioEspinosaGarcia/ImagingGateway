package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.lookup.LookupContext;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.targetUri.URIResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import org.springframework.web.util.UriComponentsBuilder;
import reactor.core.publisher.Flux;

import java.net.URI;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@RestController
@RequestMapping(value = {"/wado", "/wado-rs"})
public class WadoRestController {

    private static final Logger LOGGER = LoggerFactory.getLogger(WadoRestController.class);

    private final GatewayMode gatewayMode;
    private final AddressingMode addressingMode;
    private final URIResolver uriResolver;
    private final WebClient webClient;

    public WadoRestController(final GatewayMode gatewayMode,
                              final AddressingMode addressingMode,
                              final URIResolver uriResolver,
                              WebClient.Builder webClientBuilder) {
        this.gatewayMode = gatewayMode;
        this.addressingMode = addressingMode;
        this.uriResolver = uriResolver;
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
            @RequestParam final MultiValueMap<String, String> queryParams,
            HttpServletRequest request
    ) {

        final LookupContext lookupContext = new LookupContext(
                gatewayMode,
                addressingMode,
                homeCommunityId,
                retrieveLocationUid,
                studyUid,
                seriesUid,
                instanceUid,
                Optional.ofNullable(queryParams.getFirst("RetrieveUrl"))
        );

        final URI targetUri = uriResolver.resolve(lookupContext)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Unable to resolve target URI"));
        URI finalUri = null;
        if (gatewayMode.equals(GatewayMode.RESPONDING)) {
            finalUri = UriComponentsBuilder.fromUri(targetUri)
                    .build(true)
                    .toUri();
        } else {
            finalUri = UriComponentsBuilder.fromUri(targetUri)
                    .queryParams(queryParams)
                    .build(true)
                    .toUri();
        }

        LOGGER.info("Forwarding WADO request to {}", finalUri);

        ClientResponse clientResponse = webClient
                .get()
                .uri(finalUri)
                .headers(headers -> copyHeaders(request, headers))
                .exchange()
                .block();

        if (clientResponse == null) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "No response from target");
        }

        HttpStatusCode status = clientResponse.statusCode();

        HttpHeaders responseHeaders = new HttpHeaders();
        clientResponse.headers().asHttpHeaders().forEach((key, values) -> {
            if (!key.equalsIgnoreCase(HttpHeaders.TRANSFER_ENCODING)) {
                responseHeaders.put(key, values);
            }
        });

        // Ensure content-type is preserved (important for multipart/dicom)
        clientResponse.headers().contentType().ifPresent(responseHeaders::setContentType);

        StreamingResponseBody stream = outputStream -> {
            clientResponse.bodyToFlux(DataBuffer.class)
                    .doOnNext(dataBuffer -> {
                        try {
                            byte[] bytes = new byte[dataBuffer.readableByteCount()];
                            dataBuffer.read(bytes);
                            outputStream.write(bytes);
                            outputStream.flush(); // important for streaming behavior
                        } catch (Exception e) {
                            throw new RuntimeException("Streaming error", e);
                        }
                    })
                    .doOnError(error -> LOGGER.error("Streaming failed", error))
                    .blockLast(); // consume the stream
        };

        return new ResponseEntity<>(stream, responseHeaders, status);
    }

    private void copyHeaders(HttpServletRequest request, HttpHeaders headers) {
        Collections.list(request.getHeaderNames()).forEach(name -> {
            if (!name.equalsIgnoreCase(HttpHeaders.HOST)
                    && !name.equalsIgnoreCase(HttpHeaders.CONTENT_LENGTH)) {
                headers.put(name, Collections.list(request.getHeaders(name)));
            }
        });
        String auth = Base64.getEncoder()
                .encodeToString("orthanc:orthanc".getBytes());

        headers.put("Authorization", List.of("Basic " + auth));
    }
}
