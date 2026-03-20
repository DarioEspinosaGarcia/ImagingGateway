package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;

import java.io.Serial;

public class UpstreamErrorException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 5414755380683215157L;
    private final HttpStatusCode status;
    private final HttpHeaders headers;
    private final byte[] body;

    public UpstreamErrorException(final HttpStatusCode status, final HttpHeaders headers, final byte[] body) {
        this.status = status;
        this.headers = headers;
        this.body = body;
    }

    public HttpStatusCode status() {
        return status;
    }

    public HttpHeaders headers() {
        return headers;
    }

    public byte[] body() {
        return body;
    }
}
