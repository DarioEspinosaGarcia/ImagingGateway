package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.stream.Collectors;

public final class RequestForwarding {

    private RequestForwarding() {}

    public static HttpHeaders copyDicomHeaders(
            final HttpServletRequest request
    ) {
        final HttpHeaders headers = new HttpHeaders();

        // Mandatory values to preserve for XC-WADO.
        for (String name : new String[]{"Accept", "MediaType", "Prefer"}) {
            Collections.list(request.getHeaders(name))
                    .forEach(value -> headers.add(name, value));
        }

        return headers;
    }

    public static String withoutRetrieveUrl(
            final String rawQuery
    ) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return null;
        }

        final String result = Arrays.stream(rawQuery.split("&", -1))
                .filter(parameter -> {
                    final int separator = parameter.indexOf('=');

                    final String rawName = separator >= 0
                            ? parameter.substring(0, separator)
                            : parameter;

                    final String name = decodeParameterName(rawName);

                    return !name.equals("RetrieveURL");
                })
                .collect(Collectors.joining("&"));

        return result.isEmpty() ? null : result;
    }

    public static void validateRetrieveUrlCardinality(
        final String rawQuery
    ) {
        if (rawQuery == null || rawQuery.isBlank()) {
            return;
        }

        long count = Arrays.stream(rawQuery.split("&", -1))
                .map(parameter -> {
                    int separator = parameter.indexOf('=');
                    return separator >= 0
                            ? parameter.substring(0, separator)
                            : parameter;
                })
                .map(RequestForwarding::decodeParameterName)
                .filter("RetrieveURL"::equals)
                .count();

        if (count > 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Duplicate RetrieveURL query parameter"
            );
        }
    }


    private static String decodeParameterName(String rawName) {
    try {
        return URLDecoder.decode(
                rawName,
                StandardCharsets.UTF_8
        );
    } catch (IllegalArgumentException ex) {
        throw new ResponseStatusException(
                HttpStatus.BAD_REQUEST,
                "Malformed query parameter name",
                ex
        );
    }
}

}
