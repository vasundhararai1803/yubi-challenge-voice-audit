package com.voiceaudit.model;

/**
 * Single spoken turn in a voice-agent call transcript.
 */
public record Utterance(
        int index,
        Speaker speaker,
        int offsetSeconds,
        String text
) {
}
