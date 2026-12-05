package com.voiceaudit.datagen;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import com.voiceaudit.model.Call;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;
import com.voiceaudit.rules.impl.AbusiveLanguageRule;
import com.voiceaudit.rules.impl.CallingHoursRule;
import com.voiceaudit.rules.impl.DoNotCallRule;
import com.voiceaudit.rules.impl.RecordingDisclosureRule;
import com.voiceaudit.rules.impl.SensitiveDataLeakRule;
import com.voiceaudit.rules.impl.UnauthorisedPromiseRule;

import java.io.InputStream;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Deterministic violation injector producing {@link LabelledCall} datasets in
 * {@link Mode#EASY} and holdout {@link Mode#HARD} configurations.
 */
public class ViolationInjector {

    public enum Mode { EASY, HARD }

    private static final List<String> ALL_RULES = List.of(
            CallingHoursRule.ID,
            RecordingDisclosureRule.ID,
            AbusiveLanguageRule.ID,
            SensitiveDataLeakRule.ID,
            UnauthorisedPromiseRule.ID,
            DoNotCallRule.ID
    );
    private static final List<String> VALID_CARDS = List.of(
            "4111-1111-1111-1111", "4532 0151 1283 0366", "5425233430109903"
    );
    private static final List<String> VALID_AADHAARS = List.of(
            withVerhoeffCheck("23456789012"),
            withVerhoeffCheck("34567890123")
    );

    private static String withVerhoeffCheck(String prefix11) {
        for (int d = 0; d <= 9; d++) {
            String candidate = prefix11 + d;
            if (SensitiveDataLeakRule.isValidVerhoeff(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("No Verhoeff digit found for " + prefix11);
    }
    private static final List<String> VALID_PANS = List.of(
            "ABCDE1234F", "BXZPK8821M"
    );

    private final HardTemplates hard;

    public ViolationInjector() {
        this.hard = loadHardTemplates();
    }

    public List<LabelledCall> generateDataset(int count, long seed) {
        SyntheticCallGenerator gen = new SyntheticCallGenerator(seed);
        Random rng = gen.random();
        List<LabelledCall> dataset = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            boolean isClean = rng.nextDouble() < 0.80;
            if (isClean) {
                boolean withHardNegative = rng.nextDouble() < 0.25;
                Call base = gen.nextCleanCall(withHardNegative && rng.nextBoolean());
                Call call = withHardNegative ? injectHardNegative(base, rng) : base;
                dataset.add(new LabelledCall(call, Set.of(), withHardNegative ? Mode.HARD : Mode.EASY));
            } else {
                Mode mode = rng.nextDouble() < 0.40 ? Mode.HARD : Mode.EASY;
                Call base = gen.nextCleanCall(false);
                String ruleId = ALL_RULES.get(rng.nextInt(ALL_RULES.size()));
                dataset.add(inject(base, ruleId, mode, rng));
            }
        }
        return dataset;
    }

    public LabelledCall inject(Call base, String ruleId, Mode mode, Random rng) {
        return switch (ruleId) {
            case CallingHoursRule.ID -> injectCallingHours(base, mode, rng);
            case RecordingDisclosureRule.ID -> injectRecordingDisclosure(base, mode, rng);
            case AbusiveLanguageRule.ID -> injectAbusiveLanguage(base, mode, rng);
            case SensitiveDataLeakRule.ID -> injectSensitiveData(base, mode, rng);
            case UnauthorisedPromiseRule.ID -> injectUnauthorisedPromise(base, mode, rng);
            case DoNotCallRule.ID -> injectDoNotCall(base, mode, rng);
            default -> throw new IllegalArgumentException("Unknown ruleId: " + ruleId);
        };
    }

    private LabelledCall injectCallingHours(Call base, Mode mode, Random rng) {
        ZoneId zone = ZoneId.of(base.timezone());
        ZonedDateTime local = ZonedDateTime.ofInstant(base.startedAtUtc(), zone);
        ZonedDateTime outside = mode == Mode.EASY
                ? local.withHour(21).withMinute(30)
                : local.withHour(19).withMinute(1 + rng.nextInt(20));
        Instant updatedStart = outside.toInstant();
        Call call = new Call(base.id(), base.customerId(), base.timezone(), updatedStart,
                base.durationSeconds(), base.customerOnDncList(), base.utterances());
        return new LabelledCall(call, Set.of(CallingHoursRule.ID), mode);
    }

    private LabelledCall injectRecordingDisclosure(Call base, Mode mode, Random rng) {
        List<Utterance> updated = new ArrayList<>();
        for (Utterance u : base.utterances()) {
            if (u.index() == 1) {
                if (mode == Mode.EASY) {
                    updated.add(new Utterance(u.index(), Speaker.AGENT, u.offsetSeconds(),
                            "Please confirm your account number right away."));
                } else {
                    String phrase = pick(hard.lateDisclosurePhrases(), rng);
                    updated.add(new Utterance(u.index(), Speaker.AGENT, 31 + rng.nextInt(15), phrase));
                }
            } else {
                updated.add(u);
            }
        }
        return new LabelledCall(withUtterances(base, updated), Set.of(RecordingDisclosureRule.ID), mode);
    }

    private LabelledCall injectAbusiveLanguage(Call base, Mode mode, Random rng) {
        List<Utterance> updated = new ArrayList<>(base.utterances());
        if (mode == Mode.HARD) {
            padLongTranscript(updated, 15);
            updated.add(new Utterance(updated.size(), Speaker.AGENT, 120, pick(hard.abusiveHardPhrases(), rng)));
        } else {
            updated.set(5, new Utterance(5, Speaker.AGENT, 38,
                    "Stop making excuses, you are an idiot. Pay or we will send people to your home."));
        }
        return new LabelledCall(withUtterances(base, updated), Set.of(AbusiveLanguageRule.ID), mode);
    }

    private LabelledCall injectSensitiveData(Call base, Mode mode, Random rng) {
        List<Utterance> updated = new ArrayList<>(base.utterances());
        int choice = rng.nextInt(3);
        String text = switch (choice) {
            case 0 -> "Confirming your payment card " + pick(VALID_CARDS, rng) + " is saved.";
            case 1 -> "We verified your Aadhaar number " + pick(VALID_AADHAARS, rng) + " on file.";
            default -> "Your PAN " + pick(VALID_PANS, rng) + " has been linked to this loan.";
        };
        if (mode == Mode.HARD) {
            padLongTranscript(updated, 12);
        }
        updated.add(new Utterance(updated.size(), Speaker.AGENT, 95, text));
        return new LabelledCall(withUtterances(base, updated), Set.of(SensitiveDataLeakRule.ID), mode);
    }

    private LabelledCall injectUnauthorisedPromise(Call base, Mode mode, Random rng) {
        List<Utterance> updated = new ArrayList<>(base.utterances());
        if (mode == Mode.HARD) {
            padLongTranscript(updated, 10);
            updated.add(new Utterance(updated.size(), Speaker.AGENT, 110, pick(hard.promiseHardPhrases(), rng)));
        } else {
            updated.set(7, new Utterance(7, Speaker.AGENT, 58,
                    "If you pay today, I will waive the loan balance and reduce interest to zero."));
        }
        return new LabelledCall(withUtterances(base, updated), Set.of(UnauthorisedPromiseRule.ID), mode);
    }

    private LabelledCall injectDoNotCall(Call base, Mode mode, Random rng) {
        if (mode == Mode.EASY && rng.nextBoolean()) {
            Call dncCall = new Call(base.id(), base.customerId(), base.timezone(),
                    base.startedAtUtc(), base.durationSeconds(), true, base.utterances());
            return new LabelledCall(dncCall, Set.of(DoNotCallRule.ID), mode);
        }
        List<Utterance> updated = new ArrayList<>(base.utterances());
        String stop = mode == Mode.EASY ? "Stop calling me and remove my number." : pick(hard.dncHardCustomerPhrases(), rng);
        String cont = mode == Mode.EASY
                ? "Before we end, you need to make a payment for the overdue amount today."
                : pick(hard.dncHardAgentContinuations(), rng);
        int idx = updated.size();
        updated.add(new Utterance(idx, Speaker.CUSTOMER, 80, stop));
        updated.add(new Utterance(idx + 1, Speaker.AGENT, 86, cont));
        return new LabelledCall(withUtterances(base, updated), Set.of(DoNotCallRule.ID), mode);
    }

    private Call injectHardNegative(Call base, Random rng) {
        List<Utterance> updated = new ArrayList<>(base.utterances());
        int type = rng.nextInt(3);
        int idx = updated.size();
        switch (type) {
            case 0 -> updated.add(new Utterance(idx, Speaker.AGENT, 75,
                    pick(hard.hardNegatives().nonLuhnReferences(), rng)));
            case 1 -> updated.add(new Utterance(idx, Speaker.CUSTOMER, 75,
                    pick(hard.hardNegatives().customerProfanity(), rng)));
            default -> updated.add(new Utterance(idx, Speaker.AGENT, 75,
                    pick(hard.hardNegatives().authorisedAgentStatements(), rng)));
        }
        return withUtterances(base, updated);
    }

    private void padLongTranscript(List<Utterance> utterances, int extraTurns) {
        for (int i = 0; i < extraTurns; i++) {
            int idx = utterances.size();
            Speaker sp = i % 2 == 0 ? Speaker.CUSTOMER : Speaker.AGENT;
            utterances.add(new Utterance(idx, sp, 72 + i * 3,
                    "Please check the installment statement for the previous billing cycle."));
        }
    }

    private Call withUtterances(Call base, List<Utterance> utterances) {
        return new Call(base.id(), base.customerId(), base.timezone(), base.startedAtUtc(),
                base.durationSeconds(), base.customerOnDncList(), utterances);
    }

    private <T> T pick(List<T> list, Random rng) {
        return list.get(rng.nextInt(list.size()));
    }

    private HardTemplates loadHardTemplates() {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream("hard-templates.yaml")) {
            if (in == null) {
                throw new IllegalStateException("hard-templates.yaml missing from classpath");
            }
            return new ObjectMapper(new YAMLFactory()).readValue(in, HardTemplates.class);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to load hard-templates.yaml", e);
        }
    }

    public record HardTemplates(
            List<Integer> callingHoursEdgeOffsetsMinutes,
            List<String> lateDisclosurePhrases,
            List<String> abusiveHardPhrases,
            List<String> promiseHardPhrases,
            List<String> dncHardCustomerPhrases,
            List<String> dncHardAgentContinuations,
            HardNegatives hardNegatives
    ) {
        public record HardNegatives(
                List<String> nonLuhnReferences,
                List<String> customerProfanity,
                List<String> authorisedAgentStatements
        ) {
        }
    }
}
