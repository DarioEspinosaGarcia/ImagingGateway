package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

public record OutboundRequestContext(
        String homeCommunityId,
        Optional<String> retrieveLocationUid,
        String studyUid,
        Optional<String> seriesUid,
        Optional<String> instanceUid,
        Optional<String> retrieveUrl,
        HttpServletRequest request
) {
}
