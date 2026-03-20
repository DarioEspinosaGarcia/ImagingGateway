package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;
import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

public record OutboundRequestContext(GatewayMode gatewayMode,
                                     AddressingMode addressingMode,
                                     String homeCommunityId,
                                     Optional<String> retrieveLocationUid,
                                     String studyUid,
                                     Optional<String> seriesUid,
                                     Optional<String> instanceUid,
                                     Optional<String> retrieveUrl,
                                     HttpServletRequest request) {
}
