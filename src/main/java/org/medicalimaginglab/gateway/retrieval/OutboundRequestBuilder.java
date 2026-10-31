package org.medicalimaginglab.gateway.retrieval;

public interface OutboundRequestBuilder {

    PreparedRequest build(OutboundRequestContext context);
}
