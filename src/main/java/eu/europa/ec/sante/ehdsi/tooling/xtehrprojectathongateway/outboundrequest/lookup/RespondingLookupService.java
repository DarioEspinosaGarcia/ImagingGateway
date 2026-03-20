package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.Optional;

@Service
@ConditionalOnProperty(name = "gateway.mode", havingValue = "responding")
public class RespondingLookupService implements LookupService<String> {
    private final LookupTableLoader lookupTableLoader;

    public RespondingLookupService(final LookupTableLoader lookupTableLoader) throws IOException {
        this.lookupTableLoader = lookupTableLoader;
        this.lookupTableLoader.loadMapping("config/responding-lookup.json");
    }

    @Override
    public Optional<String> lookup(final OutboundRequestContext outboundRequestContext) {
        return outboundRequestContext.retrieveLocationUid().map(lookupTableLoader::lookup);
    }
}
