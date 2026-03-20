package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway.outboundrequest.lookup;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

@Component
public class LookupTableLoader {
    private final ObjectMapper objectMapper;
    private Map<String, String> lookupTable;

    public LookupTableLoader(final ObjectMapper objectMapper) throws Exception {
        this.objectMapper = objectMapper;
    }

    void loadMapping(final String resource) throws IOException {
        final InputStream inputStream = new ClassPathResource(resource).getInputStream();
        lookupTable = objectMapper.readValue(
                inputStream,
                new TypeReference<>() {
                }
        );

    }

    String lookup(final String key) {
        return lookupTable.get(key);
    }
}
