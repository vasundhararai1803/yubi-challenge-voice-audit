package com.voiceaudit.rules;

import com.voiceaudit.policy.PolicyConfig;
import com.voiceaudit.policy.PolicyLoader;
import com.voiceaudit.rules.impl.AbusiveLanguageRule;
import com.voiceaudit.rules.impl.CallingHoursRule;
import com.voiceaudit.rules.impl.DoNotCallRule;
import com.voiceaudit.rules.impl.RecordingDisclosureRule;
import com.voiceaudit.rules.impl.SensitiveDataLeakRule;
import com.voiceaudit.rules.impl.UnauthorisedPromiseRule;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Instantiates and exposes all compiled policy rules in deterministic order.
 */
@Component
public class RuleRegistry {

    private final List<Rule> rules;

    @org.springframework.beans.factory.annotation.Autowired
    public RuleRegistry(PolicyLoader policyLoader) {
        this(policyLoader.getConfig());
    }

    public RuleRegistry(PolicyConfig config) {
        this.rules = List.of(
                new CallingHoursRule(config.callingHours()),
                new RecordingDisclosureRule(config.recordingDisclosure()),
                new AbusiveLanguageRule(config.abusiveLanguage()),
                new SensitiveDataLeakRule(config.sensitiveData()),
                new UnauthorisedPromiseRule(config.unauthorisedPromises()),
                new DoNotCallRule(config.doNotCall())
        );
    }

    public List<Rule> getRules() {
        return rules;
    }
}
