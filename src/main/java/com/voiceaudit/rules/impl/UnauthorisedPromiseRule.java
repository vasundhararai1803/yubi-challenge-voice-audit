package com.voiceaudit.rules.impl;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyConfig.UnauthorisedPromisesPolicy;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.TextNormalizer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Flags unauthorised financial promises by the AGENT unless accompanied by an
 * authorised exception phrasing in the same clause.
 */
public class UnauthorisedPromiseRule implements Rule {

    public static final String ID = "UNAUTHORISED_PROMISE";
    private static final Pattern CLAUSE_SPLIT = Pattern.compile("[,;!?]+|\\.(?:\\s+|$)|\\b(?:but|however)\\b");

    private final List<Pattern> promisePatterns;
    private final List<Pattern> exceptionPatterns;

    public UnauthorisedPromiseRule(UnauthorisedPromisesPolicy policy) {
        this.promisePatterns = policy.promisePatterns().stream()
                .map(p -> Pattern.compile(p, Pattern.CASE_INSENSITIVE))
                .toList();
        this.exceptionPatterns = policy.authorisedExceptions().stream()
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
        List<Violation> violations = new ArrayList<>();
        for (Utterance utterance : call.utterances()) {
            if (utterance.speaker() != Speaker.AGENT || utterance.text() == null) {
                continue;
            }
            for (String clause : CLAUSE_SPLIT.split(utterance.text())) {
                String normalized = TextNormalizer.normalizeBasic(clause);
                if (normalized.isEmpty() || matchesException(normalized)) {
                    continue;
                }
                String deobfuscated = TextNormalizer.deobfuscate(clause);
                if (matchesException(deobfuscated)) {
                    continue;
                }
                String matched = matchPromise(normalized);
                if (matched == null) {
                    matched = matchPromise(deobfuscated);
                }
                if (matched != null) {
                    violations.add(new Violation(
                            ID,
                            severity(),
                            utterance.text(),
                            utterance.index(),
                            "Agent made an unauthorised promise matching '" + matched + "'"
                    ));
                    break;
                }
            }
        }
        return violations;
    }

    private boolean matchesException(String normalizedClause) {
        for (Pattern ex : exceptionPatterns) {
            if (ex.matcher(normalizedClause).find()) {
                return true;
            }
        }
        return false;
    }

    private String matchPromise(String normalizedClause) {
        for (Pattern promise : promisePatterns) {
            Matcher m = promise.matcher(normalizedClause);
            if (m.find()) {
                return m.group();
            }
        }
        return null;
    }
}
