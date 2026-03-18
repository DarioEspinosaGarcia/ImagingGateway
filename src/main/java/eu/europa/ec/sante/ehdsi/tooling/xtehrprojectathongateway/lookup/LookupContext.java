package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.lookup;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.AddressingMode;
import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.config.GatewayMode;

import java.util.Optional;

public record LookupContext(GatewayMode gatewayMode,
                            AddressingMode addressingMode,
                            String homeCommunityId,
                            Optional<String> retrieveLocationUid,
                            String studyUid,
                            Optional<String> seriesUid,
                            Optional<String> instanceUid,
                            Optional<String> retrieveUrl) {
}
