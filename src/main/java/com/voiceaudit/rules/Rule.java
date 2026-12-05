package com.voiceaudit.rules;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Violation;

import java.util.List;

/**
 * Pure stateless compliance rule evaluated against a single {@link Call}.
 */
public interface Rule {

    String id();

    Severity severity();

    List<Violation> check(Call call);
}
