package com.voiceaudit.policy;

import java.util.List;

/**
 * Strongly typed representation of {@code config/policy.yaml}.
 */
public record PolicyConfig(
        CallingHoursPolicy callingHours,
        RecordingDisclosurePolicy recordingDisclosure,
        AbusiveLanguagePolicy abusiveLanguage,
        SensitiveDataPolicy sensitiveData,
        UnauthorisedPromisesPolicy unauthorisedPromises,
        DoNotCallPolicy doNotCall
) {

    public record CallingHoursPolicy(
            String start,
            String end
    ) {
    }

    public record RecordingDisclosurePolicy(
            int deadlineSeconds,
            List<String> acceptedPatterns
    ) {
    }

    public record AbusiveLanguagePolicy(
            List<String> abusiveTerms,
            List<String> threatPatterns,
            List<String> negationPrefixes
    ) {
    }

    public record SensitiveDataPolicy(
            String cardPattern,
            String aadhaarPattern,
            String panPattern
    ) {
    }

    public record UnauthorisedPromisesPolicy(
            List<String> promisePatterns,
            List<String> authorisedExceptions
    ) {
    }

    public record DoNotCallPolicy(
            List<String> customerStopPhrases,
            List<String> pitchContinuationPhrases
    ) {
    }
}
