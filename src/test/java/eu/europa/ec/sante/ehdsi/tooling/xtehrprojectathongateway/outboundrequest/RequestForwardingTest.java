package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.*;

class RequestForwardingTest {

    @Test
    void removesRetrieveUrlAndPreservesOtherParameters() {
        assertEquals(
                "quality=90",
                RequestForwarding.withoutRetrieveUrl(
                        "RetrieveURL=https%3A%2F%2Fexample.org&quality=90"
                )
        );
    }

    @Test
    void removesEncodedRetrieveUrlParameterName() {
        assertEquals(
                "quality=90",
                RequestForwarding.withoutRetrieveUrl(
                        "Retrieve%55RL=example&quality=90"
                )
        );
    }

    @Test
    void preservesOtherQueryParameterNames() {
        assertEquals(
                "quality=90",
                RequestForwarding.withoutRetrieveUrl("quality=90")
        );
    }

    @Test
    void returnsNullForEmptyQuery() {
        assertNull(RequestForwarding.withoutRetrieveUrl(null));
        assertNull(RequestForwarding.withoutRetrieveUrl(""));
    }

    @Test
    void preservesAcceptAndPreferHeaders() {
        var request = new MockHttpServletRequest();

        request.addHeader(
                "Accept",
                "multipart/related; type=application/dicom"
        );
        request.addHeader(
                "Prefer",
                "IHE-XC-WADO-gateway-bypass"
        );

        HttpHeaders headers =
                RequestForwarding.copyDicomHeaders(request);

        assertEquals(
                "multipart/related; type=application/dicom",
                headers.getFirst(HttpHeaders.ACCEPT)
        );
        assertEquals(
                "IHE-XC-WADO-gateway-bypass",
                headers.getFirst("Prefer")
        );
    }

    @Test
    void rejectsDuplicatedRetrieveUrl() {
        assertThrows(
                ResponseStatusException.class,
                () -> RequestForwarding.validateRetrieveUrlCardinality(
                        "RetrieveURL=https://a.example&RetrieveURL=https://b.example"
                )
        );
    }
}
