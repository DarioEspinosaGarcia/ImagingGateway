
package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

import java.net.URI;

public record PreparedRequest(
        HttpMethod method,
        URI uri,
        HttpHeaders headers
) {

    public static PreparedRequest get(
            final URI uri,
            final HttpHeaders headers
    ) {
        return new PreparedRequest(
                HttpMethod.GET,
                uri,
                headers
        );
    }

    public static PreparedRequest get(final URI uri) {
        return get(uri, new HttpHeaders());
    }
}
