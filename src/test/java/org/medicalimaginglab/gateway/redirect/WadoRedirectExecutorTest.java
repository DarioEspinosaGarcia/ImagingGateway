package org.medicalimaginglab.gateway.redirect;

import org.medicalimaginglab.gateway.retrieval.PreparedRequest;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class WadoRedirectExecutorTest {

    private static final URI SOURCE = URI.create(
            "https://ids-a.example:8445/dicomweb/studies/1.2.3"
    );

    private static final URI SECONDARY = URI.create(
            "https://ids-b.example:8445/dicomweb/studies/1.2.3"
    );

    @Test
    void followsConventional307AndReturnsFinalPayload() {
        RestClient.Builder builder = RestClient.builder();

        MockRestServiceServer server =
                MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo(SOURCE))
                .andRespond(
                        withStatus(HttpStatus.TEMPORARY_REDIRECT)
                                .header(
                                        HttpHeaders.LOCATION,
                                        SECONDARY.toString()
                                )
                );

        server.expect(requestTo(SECONDARY))
                .andRespond(
                        withSuccess(
                                "DICOM-TEST",
                                MediaType.APPLICATION_OCTET_STREAM
                        )
                );

        var policy = new GatewayRedirectPolicy(
                "https://ids-b.example:8445", 3
        );

        var executor = new WadoRedirectExecutor(
                builder.build(), policy
        );

        byte[] result = executor.execute(
                PreparedRequest.get(SOURCE),
                (request, response) -> {
                    try {
                        return response.getBody().readAllBytes();
                    } finally {
                        response.close();
                    }
                }
        );

        assertArrayEquals(
                "DICOM-TEST".getBytes(StandardCharsets.UTF_8),
                result
        );

        server.verify();
    }

    @Test
    void doesNotFollowValidGatewayBypass307() {
        RestClient.Builder builder = RestClient.builder();

        MockRestServiceServer server =
                MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo(SOURCE))
                .andRespond(
                        withStatus(HttpStatus.TEMPORARY_REDIRECT)
                                .header(
                                        HttpHeaders.LOCATION,
                                        "https://download.example/dicomweb/studies/1.2.3"
                                )
                                .header(
                                        "Preference-Applied",
                                        "IHE-XC-WADO-gateway-bypass"
                                )
                                .header(
                                        "IHE-XC-WADO-grantReference",
                                        "opaque-test-reference"
                                )
                                .header(
                                        HttpHeaders.CACHE_CONTROL,
                                        "no-store"
                                )
                );

        HttpHeaders headers = new HttpHeaders();
        headers.set(
                "Prefer",
                "IHE-XC-WADO-gateway-bypass"
        );

        var executor = new WadoRedirectExecutor(
                builder.build(),
                new GatewayRedirectPolicy("", 3)
        );

        int status = executor.execute(
                PreparedRequest.get(SOURCE, headers),
                (request, response) -> {
                    try {
                        return response.getStatusCode().value();
                    } finally {
                        response.close();
                    }
                }
        );

        assertEquals(307, status);

        // Only the first request was expected.
        // An unintended public GET fails the test.
        server.verify();
    }

    @Test
    void rejectsRedirectLoop() {
        RestClient.Builder builder = RestClient.builder();

        MockRestServiceServer server =
                MockRestServiceServer.bindTo(builder).build();

        server.expect(requestTo(SOURCE))
                .andRespond(
                        withStatus(HttpStatus.TEMPORARY_REDIRECT)
                                .header(
                                        HttpHeaders.LOCATION,
                                        SOURCE.toString()
                                )
                );

        var executor = new WadoRedirectExecutor(
                builder.build(),
                new GatewayRedirectPolicy("", 3)
        );

        assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> executor.execute(
                        PreparedRequest.get(SOURCE),
                        (request, response) -> {
                            try {
                                return response.getStatusCode().value();
                            } finally {
                                response.close();
                            }
                        }
                )
        );

        server.verify();
    }
}
