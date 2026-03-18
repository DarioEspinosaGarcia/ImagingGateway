package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.lookup;

import java.util.Optional;

public interface LookupService<T> {
    Optional<T> lookup(LookupContext lookupContext);
}