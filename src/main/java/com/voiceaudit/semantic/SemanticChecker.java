package com.voiceaudit.semantic;

import com.voiceaudit.model.Call;

/**
 * Optional off-critical-path semantic risk scorer returning a risk value in [0.0, 1.0].
 */
public interface SemanticChecker {

    double score(Call call);
}
