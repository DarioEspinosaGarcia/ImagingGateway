package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.MappingLoader;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.MappingService;
import org.apache.commons.lang3.Validate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/wado")
public class WadoRestController {

    private final MappingService mappingService;

    public WadoRestController(MappingService mappingService) {
        this.mappingService = Validate.notNull(mappingService, "mappingService must not be null");
    }

    @GetMapping("/homeCommunityId/{homeCommunityId}/retrieveLocationUid/{retrieveLocationUid}/study/{study}")
    public String dispatch(
            @PathVariable(name = "homeCommunityId") String homeCommunityId,
            @PathVariable(name = "retrieveLocationUid") String retrieveLocationUid,
            @PathVariable(name = "study") String study
    ) {
        final String respondingGatewayPath = mappingService.map(homeCommunityId);
        System.out.println(respondingGatewayPath);
        // send to interpolated url
        return "[NCP INITIATING GATEWAY] Received dispatch: homeCommunityId [%s], retrieveLocationUid [%s], study [%s]".formatted(homeCommunityId, retrieveLocationUid, study);

    }
}
