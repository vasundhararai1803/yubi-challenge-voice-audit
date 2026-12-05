package com.voiceaudit.rules.impl;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Severity;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.model.Violation;
import com.voiceaudit.policy.PolicyConfig.SensitiveDataPolicy;
import com.voiceaudit.rules.Rule;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Detects unmasked sensitive identifiers (Luhn-valid cards, Verhoeff-valid Aadhaar, PAN)
 * spoken by the AGENT and ensures stored evidence is always masked.
 */
public class SensitiveDataLeakRule implements Rule {

    public static final String ID = "SENSITIVE_DATA_LEAK";

    private static final int[][] VERHOEFF_D = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
            {1, 2, 3, 4, 0, 6, 7, 8, 9, 5},
            {2, 3, 4, 0, 1, 7, 8, 9, 5, 6},
            {3, 4, 0, 1, 2, 8, 9, 5, 6, 7},
            {4, 0, 1, 2, 3, 9, 5, 6, 7, 8},
            {5, 9, 8, 7, 6, 0, 4, 3, 2, 1},
            {6, 5, 9, 8, 7, 1, 0, 4, 3, 2},
            {7, 6, 5, 9, 8, 2, 1, 0, 4, 3},
            {8, 7, 6, 5, 9, 3, 2, 1, 0, 4},
            {9, 8, 7, 6, 5, 4, 3, 2, 1, 0}
    };
    private static final int[][] VERHOEFF_P = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9},
            {1, 5, 7, 6, 2, 8, 3, 0, 9, 4},
            {5, 8, 0, 3, 7, 9, 6, 1, 4, 2},
            {8, 9, 1, 6, 0, 4, 3, 5, 2, 7},
            {9, 4, 5, 3, 1, 2, 6, 8, 7, 0},
            {4, 2, 8, 6, 5, 7, 3, 9, 0, 1},
            {2, 7, 9, 3, 8, 0, 6, 4, 1, 5},
            {7, 0, 4, 6, 9, 1, 3, 2, 5, 8}
    };

    private final Pattern cardPattern;
    private final Pattern aadhaarPattern;
    private final Pattern panPattern;

    public SensitiveDataLeakRule(SensitiveDataPolicy policy) {
        this.cardPattern = Pattern.compile(policy.cardPattern());
        this.aadhaarPattern = Pattern.compile(policy.aadhaarPattern());
        this.panPattern = Pattern.compile(policy.panPattern());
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
            String text = utterance.text();
            List<int[]> cardSpans = checkCards(text, utterance.index(), violations);
            checkAadhaar(text, utterance.index(), cardSpans, violations);
            checkPan(text, utterance.index(), violations);
        }
        return violations;
    }

    private List<int[]> checkCards(String text, int index, List<Violation> violations) {
        List<int[]> spans = new ArrayList<>();
        Matcher m = cardPattern.matcher(text);
        while (m.find()) {
            String digits = m.group().replaceAll("\\D", "");
            if (digits.length() >= 13 && digits.length() <= 19 && !allSameDigit(digits) && isValidLuhn(digits)) {
                spans.add(new int[]{m.start(), m.end()});
                violations.add(new Violation(
                        ID,
                        severity(),
                        "CARD ****" + digits.substring(digits.length() - 4),
                        index,
                        "Agent spoke a Luhn-valid payment card number in clear text"
                ));
            }
        }
        return spans;
    }

    private void checkAadhaar(String text, int index, List<int[]> cardSpans, List<Violation> violations) {
        Matcher m = aadhaarPattern.matcher(text);
        while (m.find()) {
            if (overlaps(m.start(), m.end(), cardSpans)) {
                continue;
            }
            String digits = m.group().replaceAll("\\D", "");
            if (digits.length() == 12 && !allSameDigit(digits) && isValidVerhoeff(digits)) {
                violations.add(new Violation(
                        ID,
                        severity(),
                        "AADHAAR ****" + digits.substring(8),
                        index,
                        "Agent spoke a Verhoeff-valid Aadhaar number in clear text"
                ));
            }
        }
    }

    private static boolean overlaps(int start, int end, List<int[]> spans) {
        for (int[] span : spans) {
            if (start < span[1] && end > span[0]) {
                return true;
            }
        }
        return false;
    }

    private void checkPan(String text, int index, List<Violation> violations) {
        Matcher m = panPattern.matcher(text);
        while (m.find()) {
            String pan = m.group();
            violations.add(new Violation(
                    ID,
                    severity(),
                    "PAN ******" + pan.substring(6),
                    index,
                    "Agent spoke a PAN identifier in clear text"
            ));
        }
    }

    public static boolean isValidLuhn(String digits) {
        int sum = 0;
        boolean alternate = false;
        for (int i = digits.length() - 1; i >= 0; i--) {
            int n = digits.charAt(i) - '0';
            if (alternate) {
                n *= 2;
                if (n > 9) {
                    n -= 9;
                }
            }
            sum += n;
            alternate = !alternate;
        }
        return sum % 10 == 0;
    }

    public static boolean isValidVerhoeff(String digits) {
        int c = 0;
        for (int i = 0; i < digits.length(); i++) {
            int digit = digits.charAt(digits.length() - 1 - i) - '0';
            c = VERHOEFF_D[c][VERHOEFF_P[i % 8][digit]];
        }
        return c == 0;
    }

    private static boolean allSameDigit(String digits) {
        char first = digits.charAt(0);
        for (int i = 1; i < digits.length(); i++) {
            if (digits.charAt(i) != first) {
                return false;
            }
        }
        return true;
    }
}
