package org.medicalimaginglab.gateway.security;

import org.medicalimaginglab.gateway.config.GatewayMode;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GatewayClientAuthorizationFilterTest {

    private static final String CERT_ATTRIBUTE =
            "jakarta.servlet.request.X509Certificate";

    private static final byte[] CERT_DER =
            "test-certificate-der".getBytes(StandardCharsets.UTF_8);

    private static String fingerprint(byte[] certificate) throws Exception {
        return HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(certificate)
        );
    }

    private static X509Certificate mockCertificate(byte[] der)
            throws Exception {
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getEncoded()).thenReturn(der);
        return certificate;
    }

    @Test
    void rejectsMissingClientCertificate() throws Exception {
        var filter = new GatewayClientAuthorizationFilter(
                GatewayMode.INITIATING,
                fingerprint(CERT_DER)
        );

        var request = new MockHttpServletRequest("GET", "/wado-rs/test");
        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(401, response.getStatus());
        assertNull(chain.getRequest());
    }

    @Test
    void rejectsUnauthorizedClientCertificate() throws Exception {
        var filter = new GatewayClientAuthorizationFilter(
                GatewayMode.INITIATING,
                "0".repeat(64)
        );

        var request = new MockHttpServletRequest("GET", "/wado-rs/test");
        request.setAttribute(
                CERT_ATTRIBUTE,
                new X509Certificate[]{mockCertificate(CERT_DER)}
        );

        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(403, response.getStatus());
        assertNull(chain.getRequest());
    }

    @Test
    void allowsAuthorizedClientCertificate() throws Exception {
        var filter = new GatewayClientAuthorizationFilter(
                GatewayMode.INITIATING,
                fingerprint(CERT_DER)
        );

        var request = new MockHttpServletRequest("GET", "/wado-rs/test");
        request.setAttribute(
                CERT_ATTRIBUTE,
                new X509Certificate[]{mockCertificate(CERT_DER)}
        );

        var response = new MockHttpServletResponse();
        var chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertEquals(200, response.getStatus());
        assertSame(request, chain.getRequest());
    }

    @Test
    void rejectsEmptyAllowlist() {
        assertThrows(
                IllegalStateException.class,
                () -> new GatewayClientAuthorizationFilter(GatewayMode.INITIATING, "")
        );
    }

    @Test
    void rejectsMalformedFingerprint() {
        assertThrows(
                IllegalStateException.class,
                () -> new GatewayClientAuthorizationFilter(
                        GatewayMode.INITIATING, "not-a-sha256-fingerprint"
                )
        );
    }
}
