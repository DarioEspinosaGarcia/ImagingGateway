package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup;

import java.util.Optional;

public interface LookupService<T> {
    Optional<T> lookup(OutboundRequestContext outboundRequestContext);
}
