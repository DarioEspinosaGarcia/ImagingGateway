package org.medicalimaginglab.gateway.redirect;

import org.medicalimaginglab.gateway.retrieval.PreparedRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.util.HashSet;
import java.util.Set;

public final class WadoRedirectExecutor {

    private static final Logger LOGGER =
            LoggerFactory.getLogger(WadoRedirectExecutor.class);

    private final RestClient client;
    private final GatewayRedirectPolicy policy;

    public WadoRedirectExecutor(
            RestClient client,
            GatewayRedirectPolicy policy
    ) {
        this.client = client;
        this.policy = policy;
    }

    public <T> T execute(
            PreparedRequest original,
            RestClient.RequestHeadersSpec.ExchangeFunction<T> handler
    ) {
        if (original.method() != HttpMethod.GET) {
            throw new ResponseStatusException(
                    HttpStatus.METHOD_NOT_ALLOWED,
                    "Only GET retrieval is supported"
            );
        }

        return executeInternal(
                original.uri(),
                original.headers(),
                0,
                new HashSet<>(),
                handler
        );
    }

    private <T> T executeInternal(
            URI target,
            HttpHeaders headers,
            int hops,
            Set<URI> visited,
            RestClient.RequestHeadersSpec.ExchangeFunction<T> handler
    ) {
        if (!visited.add(target.normalize())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_GATEWAY,
                    "HTTP redirect loop detected"
            );
        }

        return client
                .method(HttpMethod.GET)
                .uri(target)
                .headers(outgoing -> {
                    headers.forEach((name, values) -> {
                        if (!"Host".equalsIgnoreCase(name)) {
                            outgoing.addAll(name, values);
                        }
                    });
                })
                .exchange((request, response) -> {

                    int status =
                            response.getStatusCode().value();

                    if (GatewayRedirectPolicy.isRedirect(status)) {
                        final GatewayRedirectPolicy.Decision decision;

                        try {
                            decision = policy.inspect(
                                    target,
                                    headers,
                                    status,
                                    response.getHeaders()
                            );
                        } catch (RuntimeException ex) {
                            response.close();
                            throw ex;
                        }

                        if (!decision.bypass()) {
                            response.close();

                            if (hops >= policy.maxHops()) {
                                throw new ResponseStatusException(
                                        HttpStatus.BAD_GATEWAY,
                                        "Maximum redirect hops exceeded"
                                );
                            }

                            LOGGER.info(
                                    "conventional_redirect_followed hop={} status={}",
                                    hops + 1,
                                    status
                            );

                            return executeInternal(
                                    decision.nextTarget(),
                                    headers,
                                    hops + 1,
                                    visited,
                                    handler
                            );
                        }

                        LOGGER.info(
                                "gateway_bypass_redirect_propagated status={}",
                                status
                        );
                    }

                    try {
                        // The final handler owns response closure.
                        // Streaming handlers close after transfer.
                        return handler.exchange(request, response);
                    } catch (IOException | RuntimeException ex) {
                        response.close();
                        throw ex;
                    }
                }, false);
    }
}
