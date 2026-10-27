package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing;

import java.net.URI;
import java.util.Optional;

public interface RetrievalLocationResolver {

    URI resolve(
            String homeCommunityId,
            String retrieveLocationUid,
            Optional<String> retrieveUrl
    );
}
