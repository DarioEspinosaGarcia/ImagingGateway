package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/wado")
public class WadoRestController {
    @GetMapping("/homeCommunityId/{homeCommunityId}/retrieveLocationUid/{retrieveLocationUid}/study/{study}")
    public String dispatch(
            @PathVariable(name = "homeCommunityId") String homeCommunityId,
            @PathVariable(name = "retrieveLocationUid") String retrieveLocationUid,
            @PathVariable(name = "study") String study
    ) {
        // lookup
        // send to interpolated url
        return "[NCP INITIATING GATEWAY] Received dispatch: homeCommunityId [%s], retrieveLocationUid [%s], study [%s]".formatted(homeCommunityId, retrieveLocationUid, study);

    }
}
