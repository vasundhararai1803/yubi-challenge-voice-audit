package com.voiceaudit.semantic;

import com.voiceaudit.model.Call;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Disabled semantic checker returning zero risk.
 */
@Component
@ConditionalOnProperty(name = "audit.semantic", havingValue = "none")
public class NoOpSemanticChecker implements SemanticChecker {

    @Override
    public double score(Call call) {
        return 0.0;
    }
}
