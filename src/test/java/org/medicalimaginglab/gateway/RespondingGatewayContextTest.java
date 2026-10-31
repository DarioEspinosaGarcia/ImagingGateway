
package org.medicalimaginglab.gateway;

import org.junit.jupiter.api.Test;

import org.medicalimaginglab.gateway.config.GatewayMode;
import org.medicalimaginglab.gateway.redirect.GatewayRedirectPolicy;
import org.medicalimaginglab.gateway.retrieval.OutboundRequestBuilder;
import org.medicalimaginglab.gateway.retrieval.RespondingGatewayOutboundRequestBuilder;
import org.medicalimaginglab.gateway.security.ConsumerBindingSigner;
import org.medicalimaginglab.gateway.security.GatewayClientAuthorizationFilter;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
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
                "gateway.mode=responding",
                "server.ssl.enabled=false",
                "gateway.inbound.allowed-client-sha256="
                + "0000000000000000000000000000000000000000000000000000000000000000"
        }
)
@AutoConfigureMockMvc(addFilters = false)
class RespondingGatewayContextTest {

    @MockitoBean(enforceOverride = true)
    private HttpComponentsClientHttpRequestFactory outboundRequestFactory;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext applicationContext;

    @Autowired
    private GatewayMode gatewayMode;

    @Autowired
    private OutboundRequestBuilder outboundRequestBuilder;

    @Autowired
    private GatewayRedirectPolicy redirectPolicy;

    @Autowired
    private GatewayClientAuthorizationFilter authorizationFilter;

    @Test
    void respondingGatewayContextAndXcWadoRouteAreConfigured()
            throws Exception {

        assertEquals(GatewayMode.RESPONDING, gatewayMode);

        assertInstanceOf(
                RespondingGatewayOutboundRequestBuilder.class,
                outboundRequestBuilder
        );

        assertNotNull(redirectPolicy);
        assertNotNull(authorizationFilter);

        // IDC binding is issued by the IIG, not by the IRG.
        assertEquals(
                0,
                applicationContext
                        .getBeanNamesForType(ConsumerBindingSigner.class)
                        .length
        );

        // No local community is configured in this isolated test.
        // The request must reach the IRG retrieval-location resolver.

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
                    "Community not served by this gateway",
                    exception.getReason()
            );
        });
    }
}
