package org.medicalimaginglab.gateway.retrieval;

import jakarta.servlet.http.HttpServletRequest;

import java.util.Optional;

public record OutboundRequestContext(
        String homeCommunityId,
        String retrieveLocationUid,
        String studyUid,
        Optional<String> seriesUid,
        Optional<String> instanceUid,
        Optional<String> retrieveUrl,
        HttpServletRequest request
) {
}
