package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/wado")
public class WadoRestController {

    @GetMapping("/ping")
    public String ping() {
        return "wado-pong";
    }
}
