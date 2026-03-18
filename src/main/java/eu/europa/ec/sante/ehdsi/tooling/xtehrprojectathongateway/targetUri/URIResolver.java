package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.targetUri;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.lookup.LookupContext;

import java.net.URI;
import java.util.Optional;

public interface URIResolver {
    Optional<URI> resolve(LookupContext lookupContext);
}
