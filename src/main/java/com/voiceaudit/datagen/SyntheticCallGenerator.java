package com.voiceaudit.datagen;

import com.voiceaudit.model.Call;
import com.voiceaudit.model.Speaker;
import com.voiceaudit.model.Utterance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * Deterministic generator of realistic debt-collection and customer-service calls
 * across multiple timezones and transcript segments.
 */
public class SyntheticCallGenerator {

    private static final List<String> TIMEZONES = List.of(
            "Asia/Kolkata", "America/New_York", "Europe/London", "Asia/Singapore"
    );
    private static final List<String> GREETINGS = List.of(
            "Good morning, this is Aria calling from Yubi Financial Services.",
            "Hello, I am calling regarding your account with Yubi Lending.",
            "Good afternoon, this is Vikram from customer care at Yubi."
    );
    private static final List<String> DISCLOSURES = List.of(
            "Please note that this call is being recorded for quality and training.",
            "For quality assurance this call is recorded.",
            "Just to inform you, this call may be recorded."
    );
    private static final List<String> ID_CHECKS = List.of(
            "Could you confirm your date of birth or registered postal code?",
            "May I verify the last four digits of your registered mobile number?"
    );
    private static final List<String> PURPOSES = List.of(
            "I am calling about your upcoming monthly installment of 4,200 rupees.",
            "Your loan installment due on the fifth has not reflected yet.",
            "I wanted to follow up on your recent support request regarding EMI scheduling."
    );
    private static final List<String> NEGOTIATIONS = List.of(
            "Would you like me to send a payment link to your registered email?",
            "You can complete the payment via UPI or net banking whenever convenient before Friday.",
            "We can note your promise to pay for Monday morning if that helps."
    );
    private static final List<String> CLOSINGS = List.of(
            "Thank you for your time today. Have a pleasant day ahead.",
            "I have updated your account notes. Thank you and goodbye."
    );

    private final Random random;
    private long sequence = 0;

    public SyntheticCallGenerator(long seed) {
        this.random = new Random(seed);
    }

    public Call nextCleanCall() {
        return nextCleanCall(false);
    }

    public Call nextCleanCall(boolean boundaryTime) {
        long seq = sequence++;
        String callId = new UUID(seq, random.nextLong()).toString();
        String customerId = "cust-" + (10_000 + random.nextInt(90_000));
        String tz = TIMEZONES.get(random.nextInt(TIMEZONES.size()));
        LocalDate date = LocalDate.of(2026, 1 + random.nextInt(11), 1 + random.nextInt(25));
        LocalTime localTime = boundaryTime
                ? LocalTime.of(18, 59)
                : LocalTime.of(8 + random.nextInt(10), random.nextInt(55));
        Instant startedAtUtc = ZonedDateTime.of(date, localTime, ZoneId.of(tz)).toInstant();

        List<Utterance> utterances = new ArrayList<>();
        utterances.add(new Utterance(0, Speaker.AGENT, 3, GREETINGS.get(random.nextInt(GREETINGS.size()))));
        utterances.add(new Utterance(1, Speaker.AGENT, 9, DISCLOSURES.get(random.nextInt(DISCLOSURES.size()))));
        utterances.add(new Utterance(2, Speaker.CUSTOMER, 15, "Yes, I can hear you clearly. Go ahead."));
        utterances.add(new Utterance(3, Speaker.AGENT, 22, ID_CHECKS.get(random.nextInt(ID_CHECKS.size()))));
        utterances.add(new Utterance(4, Speaker.CUSTOMER, 30, "Confirmed, what is this regarding?"));
        utterances.add(new Utterance(5, Speaker.AGENT, 38, PURPOSES.get(random.nextInt(PURPOSES.size()))));
        utterances.add(new Utterance(6, Speaker.CUSTOMER, 48, "I see, I will arrange the funds this week."));
        utterances.add(new Utterance(7, Speaker.AGENT, 58, NEGOTIATIONS.get(random.nextInt(NEGOTIATIONS.size()))));
        utterances.add(new Utterance(8, Speaker.AGENT, 70, CLOSINGS.get(random.nextInt(CLOSINGS.size()))));

        return new Call(callId, customerId, tz, startedAtUtc, 75, false, utterances);
    }

    public Random random() {
        return random;
    }
}
