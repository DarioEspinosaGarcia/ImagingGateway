package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.RequestForwarding;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.interfaces.RSAPrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Component
@ConditionalOnProperty(
        name = "gateway.mode",
        havingValue = "initiating",
        matchIfMissing = true
)
public class ConsumerBindingSigner {

    public static final String HEADER = "IHE-XC-WADO-IDC-Binding";

    private static final String TYPE = "poc-idc-binding+jwt";
    private static final String CERT_ATTRIBUTE =
            "jakarta.servlet.request.X509Certificate";
    private static final int MAX_TOKEN_LENGTH = 4096;

    private static final Logger LOGGER =
            LoggerFactory.getLogger(ConsumerBindingSigner.class);

    private final ObjectMapper objectMapper;
    private final PrivateKey privateKey;
    private final String issuer;
    private final String audience;

    public ConsumerBindingSigner(
            ObjectMapper objectMapper,
            @Value("${gateway.consumer-binding.issuer}") String issuer,
            @Value("${gateway.consumer-binding.audience}") String audience,
            @Value("${gateway.consumer-binding.private-key-file}") String keyFile
    ) throws Exception {
        if (issuer.isBlank() || audience.isBlank()) {
            throw new IllegalStateException(
                    "IDC binding issuer and audience are required"
            );
        }

        this.objectMapper = objectMapper;
        this.issuer = issuer;
        this.audience = audience;

        String pem = Files.readString(
                Path.of(keyFile),
                StandardCharsets.US_ASCII
        );

        String encoded = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");

        PrivateKey parsedKey = KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(
                        Base64.getDecoder().decode(encoded)
                ));

        if (!(parsedKey instanceof RSAPrivateKey rsa)
                || rsa.getModulus().bitLength() < 2048) {
            throw new IllegalStateException(
                    "IDC binding requires an RSA private key of at least 2048 bits"
            );
        }

        this.privateKey = parsedKey;
    }

    public String issue(
            OutboundRequestContext context,
            HttpHeaders outgoingHeaders
    ) {
        var request = context.request();

        if (!"GET".equals(request.getMethod())) {
            throw new ResponseStatusException(
                    HttpStatus.METHOD_NOT_ALLOWED,
                    "IDC binding supports GET retrieval only"
            );
        }

        Object attribute = request.getAttribute(CERT_ATTRIBUTE);

        if (!(attribute instanceof X509Certificate[] chain)
                || chain.length == 0) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Authenticated IDC certificate required"
            );
        }

        var acceptValues = outgoingHeaders.get(HttpHeaders.ACCEPT);

        if (acceptValues != null && acceptValues.size() != 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Use a single Accept header field"
            );
        }

        String accept = outgoingHeaders.getFirst(HttpHeaders.ACCEPT);

        if (accept == null) {
            accept = "application/dicom";
        }

        outgoingHeaders.set(HttpHeaders.ACCEPT, accept);

        String resource = "studies/" + context.studyUid();

        if (context.seriesUid().isPresent()) {
            resource += "/series/" + context.seriesUid().get();
        }

        if (context.instanceUid().isPresent()) {
            resource += "/instances/" + context.instanceUid().get();
        }

        String query = RequestForwarding.withoutRetrieveUrl(
                request.getQueryString()
        );

        if (query == null) {
            query = "";
        }

        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(chain[0].getEncoded());

            long now = Instant.now().getEpochSecond();
            String assertionId = UUID.randomUUID().toString();

            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put("iss", issuer);
            claims.put("aud", audience);
            claims.put("iat", now);
            claims.put("nbf", now);
            claims.put("exp", now + 60);
            claims.put("jti", assertionId);
            claims.put("cnf", Map.of("x5t#S256", base64Url(digest)));
            claims.put("method", "GET");
            claims.put("resource", resource);
            claims.put("query", query);
            claims.put("accept", accept);

            String protectedHeader = base64Url(
                    objectMapper.writeValueAsBytes(
                            Map.of("alg", "RS256", "typ", TYPE)
                    )
            );

            String payload = base64Url(
                    objectMapper.writeValueAsBytes(claims)
            );

            String signingInput = protectedHeader + "." + payload;

            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(privateKey);
            signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));

            String token = signingInput + "." + base64Url(signer.sign());

            if (token.length() > MAX_TOKEN_LENGTH) {
                throw new ResponseStatusException(
                        HttpStatus.BAD_REQUEST,
                        "IDC binding context is too large"
                );
            }

            LOGGER.info(
                    "idc_binding_issued assertion_id={} idc_sha256={}",
                    assertionId,
                    HexFormat.of().formatHex(digest)
            );

            return token;

        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "Unable to create IDC binding",
                    ex
            );
        }
    }

    private static String base64Url(byte[] value) {
        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(value);
    }
}