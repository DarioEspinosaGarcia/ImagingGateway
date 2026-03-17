package eu.europa.ec.sante.ehdsi.tooling.xtehrprojectathongateway;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.InputStream;
import java.util.Map;

@Component
public class MappingLoader {

    private final Map<String, String> mapping;

    public MappingLoader() throws Exception {
        ObjectMapper mapper = new ObjectMapper();

        InputStream inputStream = new ClassPathResource("config/mapping.json").getInputStream();

        this.mapping = mapper.readValue(
                inputStream,
                new TypeReference<>() {}
        );
    }

    public String getValue(String key) {
        return mapping.get(key);
    }
}
