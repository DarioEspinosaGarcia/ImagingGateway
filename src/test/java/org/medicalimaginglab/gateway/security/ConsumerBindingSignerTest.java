
package org.medicalimaginglab.gateway.security;

import org.medicalimaginglab.gateway.retrieval.OutboundRequestContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.cert.X509Certificate;

import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConsumerBindingSignerTest {

    private static final String ISSUER =
            "urn:medical-imaging-lab:iig:test";

    private static final String AUDIENCE =
            "urn:medical-imaging-lab:ids:test";

    private static final String CERT_ATTRIBUTE =
            "jakarta.servlet.request.X509Certificate";

    // Test fixture: simulated DER bytes, not a real X.509 certificate.
    private static final byte[] IDC_CERT_DER =
            "test-idc-certificate-der".getBytes(StandardCharsets.US_ASCII);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @TempDir
    Path tempDir;

    private KeyPair keyPair;
    private ConsumerBindingSigner signer;

    @BeforeEach
    void setUp() throws Exception {

        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("RSA");

        generator.initialize(2048);
        keyPair = generator.generateKeyPair();

        signer = new ConsumerBindingSigner(
                MAPPER,
                ISSUER,
                AUDIENCE,
                writePrivateKey(keyPair)
        );
    }

    @Test
    void issuesValidRs256JwtBoundToIdcCertificateAndRequest()
            throws Exception {

        MockHttpServletRequest request = authorizedRequest();

        request.setQueryString(
                "RetrieveURL=https%3A%2F%2Frepository.example%2Fdicomweb"
                + "&foo=bar"
        );

        OutboundRequestContext context = context(
                request,
                Optional.of("1.2.3.5"),
                Optional.of("1.2.3.6")
        );

        HttpHeaders headers = new HttpHeaders();
        headers.set(
                HttpHeaders.ACCEPT,
                "multipart/related; type=application/dicom"
        );

        long before = System.currentTimeMillis() / 1000;

        String token = signer.issue(context, headers);

        long after = System.currentTimeMillis() / 1000;

        String[] parts = token.split("\\.", -1);

        assertEquals(3, parts.length);

        // Verify the actual RS256 signature.
        Signature verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(keyPair.getPublic());

        verifier.update(
                (parts[0] + "." + parts[1])
                        .getBytes(StandardCharsets.US_ASCII)
        );

        assertTrue(
                verifier.verify(
                        Base64.getUrlDecoder().decode(parts[2])
                ),
                "JWT signature must verify with the matching RSA public key"
        );

        JsonNode jwtHeader = decodeJson(parts[0]);
        JsonNode claims = decodeJson(parts[1]);

        assertEquals("RS256", jwtHeader.path("alg").asText());
        assertEquals(
                "poc-idc-binding+jwt",
                jwtHeader.path("typ").asText()
        );

        assertEquals(ISSUER, claims.path("iss").asText());
        assertEquals(AUDIENCE, claims.path("aud").asText());

        long issuedAt = claims.path("iat").asLong();

        assertTrue(issuedAt >= before);
        assertTrue(issuedAt <= after);

        assertEquals(issuedAt, claims.path("nbf").asLong());
        assertEquals(issuedAt + 60, claims.path("exp").asLong());

        assertDoesNotThrow(
                () -> UUID.fromString(claims.path("jti").asText())
        );

        // Certificate binding: SHA-256 of the IDC certificate DER.
        byte[] certificateDigest = MessageDigest
                .getInstance("SHA-256")
                .digest(IDC_CERT_DER);

        String expectedThumbprint = Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(certificateDigest);

        assertEquals(
                expectedThumbprint,
                claims.path("cnf").path("x5t#S256").asText()
        );

        assertEquals("GET", claims.path("method").asText());

        assertEquals(
                "studies/1.2.3.4/series/1.2.3.5/instances/1.2.3.6",
                claims.path("resource").asText()
        );

        // RetrieveURL must not appear in the bound DICOMweb query.
        assertEquals("foo=bar", claims.path("query").asText());

        assertEquals(
                "multipart/related; type=application/dicom",
                claims.path("accept").asText()
        );
    }

    @Test
    void defaultsAcceptToApplicationDicomWhenAbsent()
            throws Exception {

        MockHttpServletRequest request = authorizedRequest();

        HttpHeaders headers = new HttpHeaders();

        String token = signer.issue(
                context(request, Optional.empty(), Optional.empty()),
                headers
        );

        JsonNode claims = tokenClaims(token);

        assertEquals(
                "application/dicom",
                headers.getFirst(HttpHeaders.ACCEPT)
        );

        assertEquals(
                "application/dicom",
                claims.path("accept").asText()
        );

        assertEquals(
                "studies/1.2.3.4",
                claims.path("resource").asText()
        );

        assertEquals("", claims.path("query").asText());
    }

    @Test
    void rejectsNonGetRequests() throws Exception {

        MockHttpServletRequest request = authorizedRequest();
        request.setMethod("POST");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> signer.issue(
                        context(request, Optional.empty(), Optional.empty()),
                        new HttpHeaders()
                )
        );

        assertEquals(
                HttpStatus.METHOD_NOT_ALLOWED,
                exception.getStatusCode()
        );
    }

    @Test
    void rejectsRequestsWithoutIdcCertificate() {

        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/wado-rs");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> signer.issue(
                        context(request, Optional.empty(), Optional.empty()),
                        new HttpHeaders()
                )
        );

        assertEquals(
                HttpStatus.UNAUTHORIZED,
                exception.getStatusCode()
        );
    }

    @Test
    void rejectsMultipleAcceptHeaderValues() throws Exception {

        MockHttpServletRequest request = authorizedRequest();

        HttpHeaders headers = new HttpHeaders();

        headers.add(HttpHeaders.ACCEPT, "application/dicom");
        headers.add(HttpHeaders.ACCEPT, "application/octet-stream");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> signer.issue(
                        context(request, Optional.empty(), Optional.empty()),
                        headers
                )
        );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                exception.getStatusCode()
        );
    }

    @Test
    void rejectsRsaKeysSmallerThan2048Bits()
            throws Exception {

        KeyPairGenerator generator =
                KeyPairGenerator.getInstance("RSA");

        generator.initialize(1024);

        String weakKeyFile = writePrivateKey(
                generator.generateKeyPair()
        );

        IllegalStateException exception = assertThrows(
                IllegalStateException.class,
                () -> new ConsumerBindingSigner(
                        MAPPER,
                        ISSUER,
                        AUDIENCE,
                        weakKeyFile
                )
        );

        assertTrue(
                exception.getMessage().contains("at least 2048 bits")
        );
    }

    @Test
    void rejectsMissingIssuerOrAudience() throws Exception {

        String keyFile = writePrivateKey(keyPair);

        assertThrows(
                IllegalStateException.class,
                () -> new ConsumerBindingSigner(
                        MAPPER,
                        "",
                        AUDIENCE,
                        keyFile
                )
        );

        assertThrows(
                IllegalStateException.class,
                () -> new ConsumerBindingSigner(
                        MAPPER,
                        ISSUER,
                        "",
                        keyFile
                )
        );
    }

    @Test
    void rejectsOversizedIdcBinding() throws Exception {

        MockHttpServletRequest request = authorizedRequest();

        request.setQueryString(
                "note=" + "x".repeat(5000)
        );

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> signer.issue(
                        context(request, Optional.empty(), Optional.empty()),
                        new HttpHeaders()
                )
        );

        assertEquals(
                HttpStatus.BAD_REQUEST,
                exception.getStatusCode()
        );
    }

    // ------------------------------------------------------------
    // Test helpers
    // ------------------------------------------------------------

    private MockHttpServletRequest authorizedRequest()
            throws Exception {

        MockHttpServletRequest request =
                new MockHttpServletRequest("GET", "/wado-rs");

        X509Certificate certificate =
                mock(X509Certificate.class);

        when(certificate.getEncoded())
                .thenReturn(IDC_CERT_DER);

        request.setAttribute(
                CERT_ATTRIBUTE,
                new X509Certificate[]{certificate}
        );

        return request;
    }

    private OutboundRequestContext context(
            MockHttpServletRequest request,
            Optional<String> seriesUid,
            Optional<String> instanceUid
    ) {
        return new OutboundRequestContext(
                "1.2.3",
                "1.2.3.10",
                "1.2.3.4",
                seriesUid,
                instanceUid,
                Optional.empty(),
                request
        );
    }

    private String writePrivateKey(KeyPair pair)
            throws Exception {

        String encoded = Base64.getMimeEncoder(
                64,
                new byte[]{'\n'}
        ).encodeToString(
                pair.getPrivate().getEncoded()
        );

        String pem =
                "-----BEGIN PRIVATE KEY-----\n"
                + encoded
                + "\n-----END PRIVATE KEY-----\n";

        Path path = tempDir.resolve(
                UUID.randomUUID() + ".pem"
        );

        Files.writeString(
                path,
                pem,
                StandardCharsets.US_ASCII
        );

        return path.toString();
    }

    private JsonNode decodeJson(String base64Url)
            throws Exception {

        return MAPPER.readTree(
                Base64.getUrlDecoder().decode(base64Url)
        );
    }

    private JsonNode tokenClaims(String token)
            throws Exception {

        String[] parts = token.split("\\.", -1);

        assertEquals(3, parts.length);

        return decodeJson(parts[1]);
    }
}
