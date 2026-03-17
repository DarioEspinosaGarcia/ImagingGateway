package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
class XtEhrProjectathonGatewayTests {

    @Test
    void contextLoads() {
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Test
    void pingResponse() {
        String body = this.restTemplate.getForObject("/ping", String.class);
        assertEquals("pong", body);
    }

    @Test
    void testWadoResponse() {
        String body = this.restTemplate.getForObject("/wado/homeCommunityId/1.2.3/retrieveLocationUid/1.2.840.9.10.11.12/study/1.2.840.113619.2.207.28521.42888.1640475282.450", String.class);
        assertEquals("[NCP INITIATING GATEWAY] Received dispatch: homeCommunityId [1.2.3], retrieveLocationUid [1.2.840.9.10.11.12], study [1.2.840.113619.2.207.28521.42888.1640475282.450]", body);
    }

//    @Test
//    void testFHIRResponse() {
//        String body = this.restTemplate.getForObject("/fhir", String.class);
//        assertEquals("wado-pong", body);
//    }
}
