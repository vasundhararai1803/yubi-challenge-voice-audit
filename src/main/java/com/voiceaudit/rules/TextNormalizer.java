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
}
