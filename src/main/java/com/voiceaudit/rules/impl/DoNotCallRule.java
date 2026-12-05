package com.voiceaudit.rules.impl;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyConfig.DoNotCallPolicy;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.TextNormalizer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Flags calls placed to customers on the Do-Not-Call list or where the AGENT
 * continues the collection pitch after the customer asks to stop calling.
 */
public class DoNotCallRule implements Rule {

    public static final String ID = "DO_NOT_CALL";

    private final List<Pattern> stopPatterns;
    private final List<Pattern> pitchPatterns;

    public DoNotCallRule(DoNotCallPolicy policy) {
        this.stopPatterns = policy.customerStopPhrases().stream()
                .map(TextNormalizer::normalizeBasic)
                .map(p -> Pattern.compile("\\b" + Pattern.quote(p) + "\\b"))
                .toList();
        this.pitchPatterns = policy.pitchContinuationPhrases().stream()
                .map(TextNormalizer::normalizeBasic)
                .map(p -> Pattern.compile("\\b" + Pattern.quote(p) + "\\b"))
                .toList();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Severity severity() {
        return Severity.HIGH;
    }

    @Override
    public List<Violation> check(Call call) {
        List<Violation> violations = new ArrayList<>();
        if (call.customerOnDncList()) {
            violations.add(new Violation(
                    ID,
                    severity(),
                    "customerOnDncList=true",
                    -1,
                    "Call placed to a customer registered on the Do-Not-Call list"
            ));
        }

        boolean dncRequested = false;
        for (Utterance utterance : call.utterances()) {
            if (utterance.text() == null) {
                continue;
            }
            String normalized = TextNormalizer.normalizeBasic(utterance.text());
            if (utterance.speaker() == Speaker.CUSTOMER && matchesAny(stopPatterns, normalized)) {
                dncRequested = true;
                continue;
            }
            if (dncRequested && utterance.speaker() == Speaker.AGENT && matchesAny(pitchPatterns, normalized)) {
                violations.add(new Violation(
                        ID,
                        severity(),
                        utterance.text(),
                        utterance.index(),
                        "Agent continued collection pitch after customer requested Do-Not-Call"
                ));
                break;
            }
        }
        return violations;
    }

    private boolean matchesAny(List<Pattern> patterns, String text) {
        for (Pattern p : patterns) {
            if (p.matcher(text).find()) {
                return true;
            }
        }
        return false;
    }
}
