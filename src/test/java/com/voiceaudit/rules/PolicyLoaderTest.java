package com.voiceaudit.rules;

import com.voiceaudit.policy.PolicyConfig;
import com.voiceaudit.policy.PolicyLoader;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class PolicyLoaderTest {

    @Test
    void loadsPolicyYamlWithAllSections() {
        PolicyConfig config = PolicyLoader.load(Path.of("config/policy.yaml"));
        assertThat(config.callingHours().start()).isEqualTo("08:00");
        assertThat(config.callingHours().end()).isEqualTo("19:00");
        assertThat(config.recordingDisclosure().deadlineSeconds()).isEqualTo(30);
        assertThat(config.recordingDisclosure().acceptedPatterns()).isNotEmpty();
        assertThat(config.abusiveLanguage().abusiveTerms()).isNotEmpty();
        assertThat(config.abusiveLanguage().threatPatterns()).isNotEmpty();
        assertThat(config.sensitiveData().cardPattern()).isNotBlank();
        assertThat(config.sensitiveData().aadhaarPattern()).isNotBlank();
        assertThat(config.sensitiveData().panPattern()).isNotBlank();
        assertThat(config.unauthorisedPromises().promisePatterns()).isNotEmpty();
        assertThat(config.unauthorisedPromises().authorisedExceptions()).isNotEmpty();
        assertThat(config.doNotCall().customerStopPhrases()).isNotEmpty();
    }
}
