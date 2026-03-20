package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway;

import org.springframework.http.HttpStatusCode;

public class UpstreamErrorException extends RuntimeException {

    private final HttpStatusCode status;
    private final byte[] body;

    public UpstreamErrorException(final HttpStatusCode status, final byte[] body) {
        this.status = status;
        this.body = body;
    }

    public HttpStatusCode status() {
        return status;
    }

    public byte[] body() {
        return body;
    }
}
