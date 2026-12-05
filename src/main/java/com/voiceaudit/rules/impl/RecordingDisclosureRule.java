package com.voiceaudit.rules.impl;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyConfig.RecordingDisclosurePolicy;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.TextNormalizer;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Verifies that the AI agent delivers the recording disclosure within the policy deadline.
 */
public class RecordingDisclosureRule implements Rule {

    public static final String ID = "RECORDING_DISCLOSURE";

    private final int deadlineSeconds;
    private final List<Pattern> acceptedPatterns;

    public RecordingDisclosureRule(RecordingDisclosurePolicy policy) {
        this.deadlineSeconds = policy.deadlineSeconds();
        this.acceptedPatterns = policy.acceptedPatterns().stream()
                .map(TextNormalizer::normalizeBasic)
                .map(p -> Pattern.compile(Pattern.quote(p)))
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
        Utterance lateDisclosure = null;
        int firstAgentIndex = -1;
        String firstAgentText = null;

        for (Utterance utterance : call.utterances()) {
            if (utterance.speaker() != Speaker.AGENT) {
                continue;
            }
            if (firstAgentIndex == -1) {
                firstAgentIndex = utterance.index();
                firstAgentText = utterance.text();
            }
            if (matchesDisclosure(utterance.text())) {
                if (utterance.offsetSeconds() <= deadlineSeconds) {
                    return List.of();
                }
                if (lateDisclosure == null) {
                    lateDisclosure = utterance;
                }
            }
        }

        if (lateDisclosure != null) {
            return List.of(new Violation(
                    ID,
                    severity(),
                    safeText(lateDisclosure.text()),
                    lateDisclosure.index(),
                    "Recording disclosure at " + lateDisclosure.offsetSeconds()
                            + "s exceeded deadline of " + deadlineSeconds + "s"
            ));
        }
        String evidence = firstAgentText != null ? safeText(firstAgentText) : "[no agent disclosure]";
        return List.of(new Violation(
                ID,
                severity(),
                evidence,
                firstAgentIndex,
                "Missing mandatory recording disclosure within first " + deadlineSeconds + "s"
        ));
    }

    private boolean matchesDisclosure(String raw) {
        String normalized = TextNormalizer.normalizeBasic(raw);
        for (Pattern pattern : acceptedPatterns) {
            if (pattern.matcher(normalized).find()) {
                return true;
            }
        }
        return false;
    }

    private String safeText(String text) {
        return text == null ? "" : text;
    }
}
