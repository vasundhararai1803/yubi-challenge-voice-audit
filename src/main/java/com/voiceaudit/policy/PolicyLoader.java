package com.voiceaudit.policy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads {@link PolicyConfig} from YAML at startup or in unit tests.
 */
@Component
public class PolicyLoader {

    private static final ObjectMapper YAML_MAPPER = new ObjectMapper(new YAMLFactory());

    private final PolicyConfig config;

    public PolicyLoader(@Value("${audit.policy-path:config/policy.yaml}") String policyPath) {
        this.config = load(Path.of(policyPath));
    }

    public PolicyConfig getConfig() {
        return config;
    }

    public static PolicyConfig load(Path path) {
        try {
            if (Files.exists(path)) {
                return YAML_MAPPER.readValue(path.toFile(), PolicyConfig.class);
            }
            Path fallback = Path.of("..", path.toString());
            if (Files.exists(fallback)) {
                return YAML_MAPPER.readValue(fallback.toFile(), PolicyConfig.class);
            }
            try (InputStream in = PolicyLoader.class.getClassLoader().getResourceAsStream("policy.yaml")) {
                if (in != null) {
                    return YAML_MAPPER.readValue(in, PolicyConfig.class);
                }
            }
            throw new IllegalStateException("Policy file not found at: " + path.toAbsolutePath());
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load policy file from: " + path, e);
        }
    }
}
