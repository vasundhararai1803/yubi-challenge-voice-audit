package com.voiceaudit.store;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Dead-letter record for calls that failed persistence after all retry attempts.
 */
@Entity
@Table(name = "dead_letter_calls")
public class DeadLetterEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "dead_letter_seq_gen")
    @SequenceGenerator(name = "dead_letter_seq_gen", sequenceName = "dead_letter_seq", allocationSize = 50)
    private Long id;

    @Column(name = "call_id")
    private String callId;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "error_message", nullable = false, columnDefinition = "TEXT")
    private String errorMessage;

    @Column(name = "failed_at", nullable = false)
    private Instant failedAt;

    protected DeadLetterEntity() {
    }

    public DeadLetterEntity(String callId, String payload, String errorMessage, Instant failedAt) {
        this.callId = callId;
        this.payload = payload;
        this.errorMessage = errorMessage;
        this.failedAt = failedAt;
    }

    public Long getId() { return id; }
    public String getCallId() { return callId; }
    public String getPayload() { return payload; }
    public String getErrorMessage() { return errorMessage; }
    public Instant getFailedAt() { return failedAt; }
}
