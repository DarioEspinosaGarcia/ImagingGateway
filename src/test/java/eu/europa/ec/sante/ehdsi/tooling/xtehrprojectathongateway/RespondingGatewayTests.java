package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(
        webEnvironment = WebEnvironment.RANDOM_PORT,
        properties = "gateway.mode=responding"
)
class RespondingGatewayTests {

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void testWadoResponse() {
        final String body = restTemplate.getForObject(
                "/wado/homeCommunityId/1.2.3/RetrieveLocationUID/1.2.840.9.10.11.12/studies/1.2.840.113619.2.207.28521.42888.1640475282.450?RetrieveUrl=hostname/dicom-web-rs/",
                String.class
        );
        assertEquals(
                "[NCP RESPONDING GATEWAY] target URI [https://hostname/dicom-web-rs/studies/1.2.840.113619.2.207.28521.42888.1640475282.450]",
                body
        );
    }
}