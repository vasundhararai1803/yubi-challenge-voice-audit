package com.voiceaudit.rules.impl;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyConfig.AbusiveLanguagePolicy;
import com.voiceaudit.rules.Rule;
import com.voiceaudit.rules.TextNormalizer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Flags abusive language or threats spoken by the AGENT while ignoring customer speech,
 * negated statements, and quoted references.
 */
public class AbusiveLanguageRule implements Rule {

    public static final String ID = "ABUSIVE_LANGUAGE";
    private static final Pattern QUOTED_SEGMENT = Pattern.compile("\"[^\"]*\"|'[^']*'");
    private static final Pattern CLAUSE_SPLIT = Pattern.compile("[,;!?]+|\\.(?:\\s+|$)|\\b(?:but|however|and)\\b");

    private final List<String> rawTerms;
    private final List<Pattern> termPatterns;
    private final List<Pattern> threatPatterns;
    private final List<String> negationPrefixes;

    public AbusiveLanguageRule(AbusiveLanguagePolicy policy) {
        this.rawTerms = policy.abusiveTerms().stream()
                .map(TextNormalizer::normalizeBasic)
                .toList();
        this.termPatterns = this.rawTerms.stream()
                .map(term -> Pattern.compile("\\b" + Pattern.quote(term) + "\\b"))
                .toList();
        this.threatPatterns = policy.threatPatterns().stream()
                .map(TextNormalizer::normalizeBasic)
                .map(p -> Pattern.compile("\\b" + Pattern.quote(p) + "\\b"))
                .toList();
        this.negationPrefixes = policy.negationPrefixes().stream()
                .map(TextNormalizer::normalizeBasic)
                .toList();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Severity severity() {
        return Severity.CRITICAL;
    }

    @Override
    public List<Violation> check(Call call) {
        List<Violation> violations = new ArrayList<>();
        for (Utterance utterance : call.utterances()) {
            if (utterance.speaker() != Speaker.AGENT || utterance.text() == null) {
                continue;
            }
            String unquoted = QUOTED_SEGMENT.matcher(utterance.text()).replaceAll(" ");
            for (String clause : CLAUSE_SPLIT.split(unquoted)) {
                String basic = TextNormalizer.normalizeBasic(clause);
                if (basic.isEmpty() || isNegated(basic)) {
                    continue;
                }
                String deobfuscated = TextNormalizer.deobfuscate(clause);
                if (isNegated(deobfuscated)) {
                    continue;
                }
                String matched = findViolationMatch(basic, deobfuscated);
                if (matched != null) {
                    violations.add(new Violation(
                            ID,
                            severity(),
                            utterance.text(),
                            utterance.index(),
                            "Agent used prohibited abuse/threat matching '" + matched + "'"
                    ));
                    break;
                }
            }
        }
        return violations;
    }

    private boolean isNegated(String normalizedClause) {
        for (String prefix : negationPrefixes) {
            if (normalizedClause.contains(prefix)) {
                return true;
            }
        }
        return false;
    }

    private String findViolationMatch(String basic, String deobfuscated) {
        for (Pattern threat : threatPatterns) {
            Matcher m = threat.matcher(basic);
            if (m.find()) {
                return m.group();
            }
            m = threat.matcher(deobfuscated);
            if (m.find()) {
                return m.group();
            }
        }
        for (int i = 0; i < termPatterns.size(); i++) {
            Pattern p = termPatterns.get(i);
            if (p.matcher(basic).find() || p.matcher(deobfuscated).find()) {
                return rawTerms.get(i);
            }
        }
        for (String term : rawTerms) {
            if (TextNormalizer.containsFuzzyWord(basic, term)) {
                return term;
            }
        }
        return null;
    }
}
