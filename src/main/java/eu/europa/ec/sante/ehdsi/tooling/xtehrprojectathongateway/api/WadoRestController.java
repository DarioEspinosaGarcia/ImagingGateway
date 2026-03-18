package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.api;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.lookup.LookupContext;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.targetUri.URIResolver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.util.Optional;

@RestController
@RequestMapping(value = {"/wado", "/wado-rs"})
public class WadoRestController {
    private static final Logger LOGGER = LoggerFactory.getLogger(WadoRestController.class);

    private final GatewayMode gatewayMode;
    private final AddressingMode addressingMode;
    private final URIResolver uriResolver;

    public WadoRestController(final GatewayMode gatewayMode, final AddressingMode addressingMode, final URIResolver uriResolver) {
        this.gatewayMode = gatewayMode;
        this.addressingMode = addressingMode;
        this.uriResolver = uriResolver;
    }

    @GetMapping(value = {"/homeCommunityId/{homeCommunityId}/studies/{studyUid}",
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}/series/{seriesUid}",
            "/homeCommunityId/{homeCommunityId}/studies/{studyUid}/series/{seriesUid}/instances/{instanceUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}",
            "/homeCommunityId/{homeCommunityId}/RetrieveLocationUID/{retrieveLocationUid}/studies/{studyUid}/series/{seriesUid}/instances/{instanceUid}"}
    )
    public String dispatch(
            @PathVariable(name = "homeCommunityId", required = true) final String homeCommunityId,
            @PathVariable(name = "retrieveLocationUid", required = false) final Optional<String> retrieveLocationUid,
            @PathVariable(name = "studyUid", required = true) final String studyUid,
            @PathVariable(name = "seriesUid", required = false) final Optional<String> seriesUid,
            @PathVariable(name = "instanceUid", required = false) final Optional<String> instanceUid,
            @RequestParam(name = "RetrieveUrl", required = false) final Optional<String> retrieveUrl
    ) {
        final LookupContext lookupContext = new LookupContext(
                gatewayMode,
                addressingMode,
                homeCommunityId,
                retrieveLocationUid,
                studyUid,
                seriesUid,
                instanceUid,
                retrieveUrl);
        final Optional<URI> targetUri = uriResolver.resolve(lookupContext);

        // send to interpolated url
        return "[NCP %s GATEWAY] target URI [%s]".formatted(gatewayMode, targetUri.orElse(null));

    }
}
