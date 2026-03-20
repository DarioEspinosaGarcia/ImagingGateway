package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import jakarta.annotation.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.client.reactive.ClientHttpRequest;
import org.springframework.web.reactive.function.BodyInserter;
import org.springframework.web.reactive.function.BodyInserters;

import java.net.URI;

public record PreparedRequest(
        HttpMethod method,
        URI uri,
        HttpHeaders headers,
        @Nullable BodyInserter<?, ? super ClientHttpRequest> body
) {
    public BodyInserter<?, ? super ClientHttpRequest> bodyOrEmpty() {
        return body != null ? body : BodyInserters.empty();
    }

    //static factory methods

    // GET
    public static PreparedRequest get(final URI uri, final HttpHeaders headers) {
        return new PreparedRequest(HttpMethod.GET, uri, headers, null);
    }

    public static PreparedRequest get(final String uri, final HttpHeaders headers) {
        return get(URI.create(uri), headers);
    }

    public static PreparedRequest get(final URI uri) {
        return get(uri, new HttpHeaders());
    }

    // POST
    public static PreparedRequest post(final URI uri, final HttpHeaders headers, final BodyInserter<?, ? super ClientHttpRequest> body) {
        return new PreparedRequest(HttpMethod.POST, uri, headers, body);
    }

    public static PreparedRequest post(final String uri, final HttpHeaders headers, final BodyInserter<?, ? super ClientHttpRequest> body) {
        return post(URI.create(uri), headers, body);
    }

    // PUT
    public static PreparedRequest put(final URI uri, final HttpHeaders headers, final BodyInserter<?, ? super ClientHttpRequest> body) {
        return new PreparedRequest(HttpMethod.PUT, uri, headers, body);
    }

    public static PreparedRequest put(final String uri, final HttpHeaders headers, final BodyInserter<?, ? super ClientHttpRequest> body) {
        return put(URI.create(uri), headers, body);
    }
}
