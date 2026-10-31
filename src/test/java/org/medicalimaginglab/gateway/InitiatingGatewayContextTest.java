
package org.medicalimaginglab.gateway;

import org.junit.jupiter.api.Test;

import org.medicalimaginglab.gateway.config.GatewayMode;
import org.medicalimaginglab.gateway.redirect.GatewayRedirectPolicy;
import org.medicalimaginglab.gateway.retrieval.InitiatingGatewayOutboundRequestBuilder;
import org.medicalimaginglab.gateway.retrieval.OutboundRequestBuilder;
import org.medicalimaginglab.gateway.security.ConsumerBindingSigner;
import org.medicalimaginglab.gateway.security.GatewayClientAuthorizationFilter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(
        classes = ImagingGatewayApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.MOCK,
        properties = {
                "gateway.mode=initiating",
                "server.ssl.enabled=false",
                "gateway.inbound.allowed-client-sha256="
                + "0000000000000000000000000000000000000000000000000000000000000000"
        }
)
@AutoConfigureMockMvc(addFilters = false)
class InitiatingGatewayContextTest {

    // Replace external TLS infrastructure: no certificate files required.
    @MockitoBean(enforceOverride = true)
    private HttpComponentsClientHttpRequestFactory outboundRequestFactory;

    // Replace key loading/signing only for this Spring context test.
    @MockitoBean(enforceOverride = true)
    private ConsumerBindingSigner consumerBindingSigner;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GatewayMode gatewayMode;

    @Autowired
    private OutboundRequestBuilder outboundRequestBuilder;

    @Autowired
    private GatewayRedirectPolicy redirectPolicy;

    @Autowired
    private GatewayClientAuthorizationFilter authorizationFilter;

    @Test
    void initiatingGatewayContextAndXcWadoRouteAreConfigured()
            throws Exception {

        assertEquals(GatewayMode.INITIATING, gatewayMode);

        assertInstanceOf(
                InitiatingGatewayOutboundRequestBuilder.class,
                outboundRequestBuilder
        );

        assertNotNull(redirectPolicy);
        assertNotNull(authorizationFilter);

        // A configured route exists, but this test does not
        // provide a community mapping or perform an external GET.
        // The controller must reach the IIG community resolver.

        mockMvc.perform(get(
                "/wado-rs/homeCommunityId/1.2.3"
                + "/RetrieveLocationUID/1.2.3.4"
                + "/studies/1.2.3.5"
        ))
        .andExpect(status().isNotFound())
        .andExpect(result -> {
            ResponseStatusException exception =
                    assertInstanceOf(
                            ResponseStatusException.class,
                            result.getResolvedException()
                    );

            assertEquals(
                    "Unknown homeCommunityId",
                    exception.getReason()
            );
        });
    }
}
