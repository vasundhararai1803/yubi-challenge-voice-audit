package com.voiceaudit.datagen;

import com.voiceaudit.model.Call;

import java.util.Set;

/**
 * Generated call paired with its ground-truth set of injected violation rule IDs.
 */
public record LabelledCall(
        Call call,
        Set<String> expectedViolations,
        ViolationInjector.Mode mode
) {
}
