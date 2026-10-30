package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.security.ConsumerBindingSigner;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.same;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.UpstreamAuthProperties;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.InitiatingGatewayOutboundRequestBuilder;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.RespondingGatewayOutboundRequestBuilder;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RoutingResolutionTest {

    private static final String HOME = "1.2.3";
    private static final String LOCATION = "1.2.840.9.10.11.12";
    private static final String STUDY = "1.2.840.113619.2.1";
    private static final String SOURCE =
            "https://dicom-proxy.medical-imaging-lab-es.com/dicomweb";

    private RoutingProperties properties() {
        return new RoutingProperties(
                HOME,
                Map.of(HOME, "http://responding-gateway:8080/wado-rs"),
                Map.of(
                        LOCATION,
                        new RoutingProperties.Location(HOME, SOURCE)
                )
        );
    }

    private RespondingGatewayOutboundRequestBuilder respondingBuilder() {
        return new RespondingGatewayOutboundRequestBuilder(
                new ConfiguredRetrievalLocationResolver(properties()),
                new UpstreamAuthProperties(
                        UpstreamAuthProperties.AuthType.NONE,
                        null,
                        null,
                        null
                )
        );
    }

    private OutboundRequestContext context(
            Optional<String> retrieveUrl,
            MockHttpServletRequest request
    ) {
        return new OutboundRequestContext(
                GatewayMode.RESPONDING,
                AddressingMode.RETRIEVE_LOCATION_URL,
                HOME,
                Optional.of(LOCATION),
                STUDY,
                Optional.empty(),
                Optional.empty(),
                retrieveUrl,
                request
        );
    }

    @Test
    void typeAResolvesByRetrieveLocationUid() {

        var request = new MockHttpServletRequest("GET", "/");
        request.setQueryString("quality=90");
        request.addHeader(
                HttpHeaders.ACCEPT,
                "multipart/related; type=application/dicom"
        );

        var result = respondingBuilder()
                .build(context(Optional.empty(), request))
                .orElseThrow();

        assertEquals(
                SOURCE + "/studies/" + STUDY + "?quality=90",
                result.uri().toASCIIString()
        );

        assertEquals(
                "multipart/related; type=application/dicom",
                result.headers().getFirst(HttpHeaders.ACCEPT)
        );
    }

    @Test
    void typeBUsesAuthorizedRetrieveUrl() {

        var request = new MockHttpServletRequest("GET", "/");
        request.setQueryString(
                "RetrieveURL=https%3A%2F%2Fdicom-proxy.medical-imaging-lab-es.com%2Fdicomweb"
                + "&quality=90"
        );

        var result = respondingBuilder()
                .build(context(Optional.of(SOURCE), request))
                .orElseThrow();

        assertEquals(
                SOURCE + "/studies/" + STUDY + "?quality=90",
                result.uri().toASCIIString()
        );

        assertFalse(
                result.uri().toASCIIString().contains("RetrieveURL")
        );
    }

    @Test
    void rejectsUnauthorizedRetrieveUrl() {

        var resolver =
                new ConfiguredRetrievalLocationResolver(properties());

        var exception = assertThrows(
                ResponseStatusException.class,
                () -> resolver.resolve(
                        HOME,
                        LOCATION,
                        Optional.of("https://untrusted.example.org/dicomweb")
                )
        );

        assertEquals(403, exception.getStatusCode().value());
    }

    @Test
    void rejectsUnknownLocation() {

        var resolver =
                new ConfiguredRetrievalLocationResolver(properties());

        var exception = assertThrows(
                ResponseStatusException.class,
                () -> resolver.resolve(
                        HOME,
                        "9.9.9",
                        Optional.empty()
                )
        );

        assertEquals(404, exception.getStatusCode().value());
    }

    @Test
    void initiatingGatewayPreservesRetrieveUrlAndQuery() {

        var request = new MockHttpServletRequest("GET", "/");
        request.setQueryString(
                "quality=90&RetrieveURL=https%3A%2F%2Fexample.org%2Fdicomweb"
        );

        request.addHeader(
                HttpHeaders.ACCEPT,
                "multipart/related; type=application/dicom"
        );

        var bindingSigner = mock(ConsumerBindingSigner.class);

        when(bindingSigner.issue(
                any(OutboundRequestContext.class),
                any(HttpHeaders.class)
        )).thenReturn("test-idc-binding");

        var builder = new InitiatingGatewayOutboundRequestBuilder(
                new ConfiguredCommunityResolver(properties()),
                bindingSigner
        );

        var context = new OutboundRequestContext(
                GatewayMode.INITIATING,
                AddressingMode.RETRIEVE_LOCATION_URL,
                HOME,
                Optional.of(LOCATION),
                STUDY,
                Optional.empty(),
                Optional.empty(),
                Optional.of("https://example.org/dicomweb"),
                request
        );

        var result = builder.build(context).orElseThrow();

        assertEquals(
                "http://responding-gateway:8080/wado-rs"
                + "/homeCommunityId/" + HOME
                + "/RetrieveLocationUID/" + LOCATION
                + "/studies/" + STUDY
                + "?quality=90"
                + "&RetrieveURL=https%3A%2F%2Fexample.org%2Fdicomweb",
                result.uri().toASCIIString()
        );

        assertEquals(
                "multipart/related; type=application/dicom",
                result.headers().getFirst(HttpHeaders.ACCEPT)
        );

        assertEquals(
                "test-idc-binding",
                result.headers().getFirst(ConsumerBindingSigner.HEADER)
        );

        verify(bindingSigner).issue(
                same(context),
                any(HttpHeaders.class)
        );

    }
}
