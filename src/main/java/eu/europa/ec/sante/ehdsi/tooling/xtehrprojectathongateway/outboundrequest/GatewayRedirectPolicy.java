package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Component
public final class GatewayRedirectPolicy {

    private static final String BYPASS =
            "IHE-XC-WADO-gateway-bypass";

    private static final String PREFERENCE_APPLIED =
            "Preference-Applied";

    private static final String GRANT =
            "IHE-XC-WADO-grantReference";

    public record Decision(boolean bypass, URI nextTarget) {}

    private final Set<String> allowedOrigins;
    private final int maxHops;

    public GatewayRedirectPolicy(
            @Value("${gateway.redirect.allowed-origins:}")
            String configuredOrigins,
            @Value("${gateway.redirect.max-hops:3}")
            int maxHops
    ) {
        if (maxHops < 1 || maxHops > 10) {
            throw new IllegalStateException(
                    "Redirect max-hops must be between 1 and 10"
            );
        }

        this.maxHops = maxHops;

        this.allowedOrigins = Arrays.stream(
                    configuredOrigins.split(",")
                )
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> {
                    URI uri = URI.create(value);
                    validateHttps(uri);

                    if ((uri.getRawPath() != null
                            && !uri.getRawPath().isEmpty()
                            && !uri.getRawPath().equals("/"))
                            || uri.getRawQuery() != null) {
                        throw new IllegalStateException(
                                "Allowed redirect origins must not contain paths or queries"
                        );
                    }

                    return origin(uri);
                })
                .collect(Collectors.toUnmodifiableSet());
    }

    public int maxHops() {
        return maxHops;
    }

    public static boolean isRedirect(int status) {
        return status == 301
                || status == 302
                || status == 303
                || status == 307
                || status == 308;
    }

    public Decision inspect(
            URI current,
            HttpHeaders sentHeaders,
            int status,
            HttpHeaders receivedHeaders
    ) {
        boolean requested = containsToken(
                sentHeaders.getOrDefault("Prefer", List.of()),
                BYPASS
        );

        boolean applied = containsToken(
                receivedHeaders.getOrDefault(
                        PREFERENCE_APPLIED, List.of()
                ),
                BYPASS
        );

        boolean grantPresent =
                receivedHeaders.containsKey(GRANT);

        // An explicit Gateway Bypass marker is never
        // treated as an ordinary HTTP redirect.
        if (applied || grantPresent) {
            if (status != 307 || !requested || !applied) {
                throw badGateway(
                        "Unsolicited or malformed Gateway Bypass redirect"
                );
            }

            String preference = one(
                    receivedHeaders, PREFERENCE_APPLIED
            );

            if (!BYPASS.equalsIgnoreCase(preference)) {
                throw badGateway(
                        "Invalid Preference-Applied value"
                );
            }

            String grant = one(receivedHeaders, GRANT);

            if (grant.length() > 512
                    || grant.chars().anyMatch(c -> c < 33 || c > 126)) {
                throw badGateway("Invalid grant reference");
            }

            String location = one(
                    receivedHeaders, HttpHeaders.LOCATION
            );

            URI publicTarget = parseLocation(location);

            // Gateway Bypass requires an absolute HTTPS URI.
            if (!publicTarget.isAbsolute()) {
                throw badGateway(
                        "Gateway Bypass Location must be absolute"
                );
            }

            validateHttps(publicTarget);

            boolean noStore = Arrays.stream(
                    String.join(",",
                            receivedHeaders.getOrDefault(
                                    HttpHeaders.CACHE_CONTROL,
                                    List.of()
                            )
                    ).split(",")
            ).anyMatch(item ->
                    item.trim().equalsIgnoreCase("no-store")
            );

            if (!noStore) {
                throw badGateway(
                        "Gateway Bypass requires Cache-Control: no-store"
                );
            }

            if (receivedHeaders.getContentLength() > 0) {
                throw badGateway(
                        "Gateway Bypass must not contain a payload"
                );
            }

            return new Decision(true, null);
        }

        // No Gateway Bypass marker: conventional HTTP redirect.
        String location = one(
                receivedHeaders, HttpHeaders.LOCATION
        );

        URI reference = parseLocation(location);
        URI next = current.resolve(reference);

        validateHttps(next);

        // The existing signed IDC binding protects the
        // original resource and raw query context.
        if (!Objects.equals(
                    current.getRawPath(), next.getRawPath())
                || !Objects.equals(
                    current.getRawQuery(), next.getRawQuery())) {
            throw badGateway(
                    "Conventional redirect changed the DICOM request context"
            );
        }

        boolean sameOrigin =
                origin(current).equals(origin(next));

        if (!sameOrigin) {
            if (!allowedOrigins.contains(origin(next))) {
                throw badGateway(
                        "Redirect destination is not allowlisted"
                );
            }

            // Never forward generic credentials to
            // another origin during automatic redirection.
            if (sentHeaders.containsKey(HttpHeaders.AUTHORIZATION)
                    || sentHeaders.containsKey(HttpHeaders.COOKIE)
                    || sentHeaders.containsKey("Proxy-Authorization")
                    || sentHeaders.containsKey("IHE-XC-WADO-IDC-Binding")) {
                throw badGateway(
                        "Cross-origin credential forwarding is prohibited"
                );
            }
        }

        return new Decision(false, next);
    }

    private static boolean containsToken(
            List<String> values,
            String expected
    ) {
        for (String value : values) {
            for (String item : value.split(",")) {
                String token = item.split(";", 2)[0].trim();

                if (token.equalsIgnoreCase(expected)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String one(
            HttpHeaders headers,
            String name
    ) {
        List<String> values = headers.get(name);

        if (values == null || values.size() != 1) {
            throw badGateway(
                    "Missing or duplicate redirect header: " + name
            );
        }

        String value = values.get(0).trim();

        if (value.isEmpty() || value.length() > 2048
                || value.chars().anyMatch(c -> c < 32 || c == 127)) {
            throw badGateway(
                    "Invalid redirect header: " + name
            );
        }

        return value;
    }

    private static URI parseLocation(String value) {
        try {
            return URI.create(value);
        } catch (IllegalArgumentException ex) {
            throw badGateway("Invalid redirect Location");
        }
    }

    private static void validateHttps(URI uri) {
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null
                || uri.getPort() == 0
                || uri.getPort() < -1) {
            throw badGateway(
                    "Redirect target must be an absolute HTTPS URI"
            );
        }
    }

    private static String origin(URI uri) {
        int port = uri.getPort() == -1
                ? 443 : uri.getPort();

        return uri.getScheme().toLowerCase(Locale.ROOT)
                + "://"
                + uri.getHost().toLowerCase(Locale.ROOT)
                + ":" + port;
    }

    private static ResponseStatusException badGateway(
            String reason
    ) {
        return new ResponseStatusException(
                HttpStatus.BAD_GATEWAY, reason
        );
    }
}
