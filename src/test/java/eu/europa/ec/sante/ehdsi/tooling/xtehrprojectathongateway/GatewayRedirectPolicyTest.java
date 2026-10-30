
package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

class GatewayRedirectPolicyTest {

    private static final URI SOURCE = URI.create(
            "https://ids-a.example:8445/dicomweb/studies/1.2.3"
    );

    private static final URI SECONDARY = URI.create(
            "https://ids-b.example:8445/dicomweb/studies/1.2.3"
    );

    private GatewayRedirectPolicy policy() {
        return new GatewayRedirectPolicy(
                "https://ids-b.example:8445", 3
        );
    }

    private HttpHeaders redirectTo(String location) {
        HttpHeaders headers = new HttpHeaders();
        headers.setLocation(URI.create(location));
        return headers;
    }

    private HttpHeaders bypassResponse() {
        HttpHeaders headers = redirectTo(
                "https://download.example/dicomweb/studies/1.2.3"
        );
        headers.set(
                "Preference-Applied",
                "IHE-XC-WADO-gateway-bypass"
        );
        headers.set(
                "IHE-XC-WADO-grantReference",
                "opaque-test-reference"
        );
        headers.setCacheControl("no-store");
        return headers;
    }

    private HttpHeaders prefersBypass() {
        HttpHeaders headers = new HttpHeaders();
        headers.set(
                "Prefer",
                "IHE-XC-WADO-gateway-bypass"
        );
        return headers;
    }

    @Test
    void ordinary307WithoutPreferIsFollowed() {
        var result = policy().inspect(
                SOURCE,
                new HttpHeaders(),
                307,
                redirectTo(SECONDARY.toString())
        );

        assertFalse(result.bypass());
        assertEquals(SECONDARY, result.nextTarget());
    }

    @Test
    void unknownPreferenceStillAllowsOrdinary307() {
        HttpHeaders request = new HttpHeaders();
        request.set("Prefer", "respond-async");

        var result = policy().inspect(
                SOURCE, request, 307,
                redirectTo(SECONDARY.toString())
        );

        assertFalse(result.bypass());
    }

    @Test
    void conventional307IsFollowedEvenWhenBypassRequested() {
        var result = policy().inspect(
                SOURCE,
                prefersBypass(),
                307,
                redirectTo(SECONDARY.toString())
        );

        assertFalse(result.bypass());
    }

    @Test
    void validRequestedBypassIsPropagated() {
        var result = policy().inspect(
                SOURCE,
                prefersBypass(),
                307,
                bypassResponse()
        );

        assertTrue(result.bypass());
        assertNull(result.nextTarget());
    }

    @Test
    void unsolicitedBypassIsRejected() {
        var error = assertThrows(
                ResponseStatusException.class,
                () -> policy().inspect(
                        SOURCE,
                        new HttpHeaders(),
                        307,
                        bypassResponse()
                )
        );

        assertEquals(502, error.getStatusCode().value());
    }

    @Test
    void incompleteBypassIsRejected() {
        HttpHeaders headers = bypassResponse();
        headers.remove("IHE-XC-WADO-grantReference");

        assertThrows(
                ResponseStatusException.class,
                () -> policy().inspect(
                        SOURCE,
                        prefersBypass(),
                        307,
                        headers
                )
        );
    }

    @Test
    void httpRedirectIsRejected() {
        assertThrows(
                ResponseStatusException.class,
                () -> policy().inspect(
                        SOURCE,
                        new HttpHeaders(),
                        307,
                        redirectTo(
                                "http://ids-b.example/dicomweb/studies/1.2.3"
                        )
                )
        );
    }

    @Test
    void unauthorizedOriginIsRejected() {
        assertThrows(
                ResponseStatusException.class,
                () -> policy().inspect(
                        SOURCE,
                        new HttpHeaders(),
                        307,
                        redirectTo(
                                "https://unknown.example/dicomweb/studies/1.2.3"
                        )
                )
        );
    }

    @Test
    void changedDicomResourceIsRejected() {
        assertThrows(
                ResponseStatusException.class,
                () -> policy().inspect(
                        SOURCE,
                        new HttpHeaders(),
                        307,
                        redirectTo(
                                "https://ids-b.example:8445/dicomweb/studies/9.9.9"
                        )
                )
        );
    }

    @Test
    void credentialsCannotCrossOrigins() {
        HttpHeaders request = new HttpHeaders();
        request.setBearerAuth("test-token");

        assertThrows(
                ResponseStatusException.class,
                () -> policy().inspect(
                        SOURCE,
                        request,
                        307,
                        redirectTo(SECONDARY.toString())
                )
        );
    }

    @Test
    void idcBindingCannotBeForwardedToAnotherOrigin() {
        HttpHeaders request = new HttpHeaders();

        request.set(
            "IHE-XC-WADO-IDC-Binding",
            "signed-test-assertion"
        );

        assertThrows(
            ResponseStatusException.class,
            () -> policy().inspect(
                    SOURCE,
                    request,
                    307,
                    redirectTo(SECONDARY.toString())
            )
        );
    }

}
