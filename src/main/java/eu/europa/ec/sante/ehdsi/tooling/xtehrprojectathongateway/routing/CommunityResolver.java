package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.routing;

import java.net.URI;

public interface CommunityResolver {

    URI resolve(String homeCommunityId);
}
