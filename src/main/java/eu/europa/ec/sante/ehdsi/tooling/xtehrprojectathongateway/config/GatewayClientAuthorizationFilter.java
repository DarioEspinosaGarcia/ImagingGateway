package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateEncodingException;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class GatewayClientAuthorizationFilter extends OncePerRequestFilter {

    private static final String CLIENT_CERT_ATTRIBUTE =
            "jakarta.servlet.request.X509Certificate";

    private final boolean enforceAuthorization;
    private final Set<String> allowedFingerprints;

    public GatewayClientAuthorizationFilter(
            @Value("${gateway.mode:initiating}") String gatewayMode,
            @Value("${gateway.inbound.allowed-client-sha256:}") String allowed
    ) {
        enforceAuthorization = switch (gatewayMode.trim().toLowerCase(Locale.ROOT)) {
            case "initiating", "responding" -> true;
            default -> throw new IllegalStateException(
                    "Unsupported gateway mode: " + gatewayMode
            );
        };

        allowedFingerprints = Arrays.stream(allowed.split(","))
                .map(String::trim)
                .map(value -> value.replace(":", "").toLowerCase(Locale.ROOT))
                .filter(value -> !value.isEmpty())
                .collect(Collectors.toUnmodifiableSet());

        if (enforceAuthorization && allowedFingerprints.isEmpty()) {
            throw new IllegalStateException(
                    "Gateway [" + gatewayMode + "] requires an inbound client certificate allowlist"
            );
        }

        for (String fingerprint : allowedFingerprints) {
            if (!fingerprint.matches("[0-9a-f]{64}")) {
                throw new IllegalStateException(
                        "Invalid SHA-256 client certificate fingerprint"
                );
            }
        }
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        if (!enforceAuthorization) {
            filterChain.doFilter(request, response);
            return;
        }

        Object attribute = request.getAttribute(CLIENT_CERT_ATTRIBUTE);

        if (!(attribute instanceof X509Certificate[] chain)
                || chain.length == 0) {

            response.sendError(
                    HttpServletResponse.SC_UNAUTHORIZED,
                    "Authenticated client certificate required"
            );
            return;
        }

        final String fingerprint;

        try {
            byte[] certificateDer = chain[0].getEncoded();

            byte[] digest = MessageDigest
                    .getInstance("SHA-256")
                    .digest(certificateDer);

            fingerprint = HexFormat.of().formatHex(digest);

        } catch (CertificateEncodingException
                 | NoSuchAlgorithmException ex) {
            throw new ServletException(
                    "Unable to calculate client certificate fingerprint", ex
            );
        }

        if (!allowedFingerprints.contains(fingerprint)) {
            response.sendError(
                    HttpServletResponse.SC_FORBIDDEN,
                    "Client certificate is not authorized"
            );
            return;
        }

        filterChain.doFilter(request, response);
    }
}
