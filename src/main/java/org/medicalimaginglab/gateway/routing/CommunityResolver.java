
package org.medicalimaginglab.gateway.routing;

import java.net.URI;

public interface CommunityResolver {

    URI resolve(String homeCommunityId);
}
