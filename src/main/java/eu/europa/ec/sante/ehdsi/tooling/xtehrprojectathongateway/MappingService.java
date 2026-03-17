package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway;

import org.springframework.stereotype.Service;

@Service
public class MappingService {

    private final MappingLoader mappingLoader;

    public MappingService(MappingLoader mappingLoader) {
        this.mappingLoader = mappingLoader;
    }

    public String map(String inputKey) {
        String value = mappingLoader.getValue(inputKey);

        if (value == null) {
            return "UNKNOWN";
        }

        return value;
    }
}