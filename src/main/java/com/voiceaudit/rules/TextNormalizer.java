package com.voiceaudit.rules;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure text normalisation and lightweight obfuscation/typo utilities for policy rules.
 */
public final class TextNormalizer {

    private static final Pattern MULTI_SPACE = Pattern.compile("\\s+");
    private static final Pattern SEPARATED_CHARS = Pattern.compile("\\b([a-z])(?:[\\s.*_-]+([a-z])){2,}\\b");
    private static final Pattern REPEATED_CHARS = Pattern.compile("(.)\\1{2,}");
    private static final Pattern NON_WORD_JOINERS = Pattern.compile("[\\u200B-\\u200D\\uFEFF]");

    private TextNormalizer() {
    }

    /**
     * NFKC-normalises, lowercases, strips zero-width characters, and collapses whitespace.
     */
    public static String normalizeBasic(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String nfkc = Normalizer.normalize(raw, Normalizer.Form.NFKC);
        String stripped = NON_WORD_JOINERS.matcher(nfkc).replaceAll("");
        return MULTI_SPACE.matcher(stripped.toLowerCase(Locale.ROOT)).replaceAll(" ").trim();
    }

    /**
     * Applies basic normalisation plus de-obfuscation for spaced/dotted letters,
     * common leetspeak characters, and elongated repeats (e.g. "fuuuuck" -> "fuck").
     */
    public static String deobfuscate(String raw) {
        String basic = normalizeBasic(raw);
        if (basic.isEmpty()) {
            return "";
        }
        String deLeet = basic
                .replace('@', 'a')
                .replace('$', 's')
                .replace('!', 'i')
                .replace('0', 'o')
                .replace('1', 'i')
                .replace('3', 'e')
                .replace('4', 'a')
                .replace('5', 's')
                .replace('7', 't');

        String collapsedTokens = collapseSeparatedSingleChars(deLeet);
        String withoutJunk = collapsedTokens.replaceAll("(?<=[a-z])[*._-]+(?=[a-z])", "");
        return REPEATED_CHARS.matcher(withoutJunk).replaceAll("$1");
    }

    private static String collapseSeparatedSingleChars(String input) {
        Matcher matcher = SEPARATED_CHARS.matcher(input);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String compact = matcher.group().replaceAll("[\\s.*_-]+", "");
            matcher.appendReplacement(out, Matcher.quoteReplacement(compact));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    /**
     * Checks whether any token in {@code normalizedText} is within edit distance 1
     * (including adjacent transpositions) of {@code targetWord}. Only enabled for
     * words of length >= 5 to avoid false positives on short tokens.
     */
    public static boolean containsFuzzyWord(String normalizedText, String targetWord) {
        if (targetWord.length() < 5 || normalizedText.isEmpty()) {
            return false;
        }
        String[] tokens = normalizedText.split("[^a-z]+");
        for (String token : tokens) {
            if (Math.abs(token.length() - targetWord.length()) <= 1
                    && isDamerauDistanceAtMostOne(token, targetWord)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDamerauDistanceAtMostOne(String a, String b) {
        if (a.equals(b)) {
            return true;
        }
        int la = a.length();
        int lb = b.length();
        if (Math.abs(la - lb) > 1) {
            return false;
        }
        if (la == lb) {
            int diffs = 0;
            int first = -1;
            int second = -1;
            for (int i = 0; i < la; i++) {
                if (a.charAt(i) != b.charAt(i)) {
                    diffs++;
                    if (diffs == 1) {
                        first = i;
                    } else if (diffs == 2) {
                        second = i;
                    } else {
                        return false;
                    }
                }
            }
            if (diffs == 1) {
                return true;
            }
            return diffs == 2 && second == first + 1
                    && a.charAt(first) == b.charAt(second)
                    && a.charAt(second) == b.charAt(first);
        }
        String shorter = la < lb ? a : b;
        String longer = la < lb ? b : a;
        int i = 0;
        int j = 0;
        boolean skipped = false;
        while (i < shorter.length() && j < longer.length()) {
            if (shorter.charAt(i) == longer.charAt(j)) {
                i++;
                j++;
            } else if (!skipped) {
                skipped = true;
                j++;
            } else {
                return false;
            }
        }
        return true;
    }
}
