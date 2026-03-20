package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup.OutboundRequestContext;

import java.util.Optional;

public interface OutboundRequestBuilder {
    Optional<PreparedRequest> build(OutboundRequestContext outboundRequestContext);
}
