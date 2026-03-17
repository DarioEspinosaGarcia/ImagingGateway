package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TestRestController {

    @GetMapping("/")
    public String home() {
        return "Spring is here!";
    }
}
