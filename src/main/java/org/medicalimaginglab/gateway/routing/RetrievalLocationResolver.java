package org.medicalimaginglab.gateway.routing;

import java.net.URI;
import java.util.Optional;

public interface RetrievalLocationResolver {

    URI resolve(
            String homeCommunityId,
            String retrieveLocationUid,
            Optional<String> retrieveUrl
    );
}
