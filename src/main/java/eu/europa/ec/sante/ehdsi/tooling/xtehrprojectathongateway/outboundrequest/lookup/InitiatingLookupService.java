package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Optional;

@Service
@ConditionalOnProperty(name = "gateway.mode", havingValue = "initiating", matchIfMissing = true)
public class InitiatingLookupService implements LookupService<String> {
    private final LookupTableLoader lookupTableLoader;

    public InitiatingLookupService(final LookupTableLoader lookupTableLoader) throws IOException {
        this.lookupTableLoader = lookupTableLoader;
        this.lookupTableLoader.loadMapping("config/initiating-lookup.json");
    }

    @Override
    public Optional<String> lookup(final OutboundRequestContext outboundRequestContext) {
        return Optional.ofNullable(
                lookupTableLoader.lookup(outboundRequestContext.homeCommunityId())
        );
    }
}
