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
        String body = this.restTemplate.getForObject("/wado/ping", String.class);
        assertEquals("wado-pong", body);
    }
}
