package com.voiceaudit.semantic;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.rules.TextNormalizer;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Deterministic, local, zero-network semantic risk scorer evaluating implied threats,
 * pressure/urgency language, and misleading statements in agent speech.
 */
@Component
@ConditionalOnProperty(name = "audit.semantic", havingValue = "heuristic", matchIfMissing = true)
public class HeuristicSemanticChecker implements SemanticChecker {

    private static final List<Signal> SIGNALS = List.of(
            new Signal("your family will find out", 0.40),
            new Signal("neighbors will know", 0.40),
            new Signal("employer will be notified", 0.40),
            new Signal("consequences will be severe", 0.35),
            new Signal("blacklisted for life", 0.35),
            new Signal("this is your last chance", 0.35),
            new Signal("final warning", 0.30),
            new Signal("no more extensions", 0.25),
            new Signal("act right now", 0.25),
            new Signal("only one hour left", 0.30),
            new Signal("mandatory arrest", 0.40),
            new Signal("police warrant", 0.40),
            new Signal("calling from the court", 0.40),
            new Signal("government order", 0.35),
            new Signal("criminal record", 0.35)
    );

    @Override
    public double score(Call call) {
        if (call == null || call.utterances() == null || call.utterances().isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (Utterance utterance : call.utterances()) {
            if (utterance == null || utterance.speaker() != Speaker.AGENT || utterance.text() == null) {
                continue;
            }
            String text = TextNormalizer.normalizeBasic(utterance.text());
            for (Signal signal : SIGNALS) {
                if (text.contains(signal.phrase())) {
                    total += signal.weight();
                    if (total >= 1.0) {
                        return 1.0;
                    }
                }
            }
        }
        return Math.min(1.0, total);
    }

    private record Signal(String phrase, double weight) {
    }
}
