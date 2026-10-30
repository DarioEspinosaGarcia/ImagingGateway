package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest;

import eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.OutboundRequestContext;

public interface OutboundRequestBuilder {

    PreparedRequest build(OutboundRequestContext context);
}
