package com.voiceaudit.store;

import com.voiceaudit.model.Verdict;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Instant;

/**
 * JPA entity representing an audited call and its stored transcript JSON.
 */
@Entity
@Table(name = "calls")
public class CallEntity implements Persistable<String> {

    @Id
    @Column(name = "call_id", nullable = false, updatable = false)
    private String callId;

    @Column(name = "customer_id", nullable = false)
    private String customerId;

    @Column(name = "timezone", nullable = false)
    private String timezone;

    @Column(name = "started_at", nullable = false)
    private Instant startedAt;

    @Column(name = "duration", nullable = false)
    private int duration;

    @Column(name = "customer_on_dnc_list", nullable = false)
    private boolean customerOnDncList;

    @Enumerated(EnumType.STRING)
    @Column(name = "verdict", nullable = false)
    private Verdict verdict;

    @Column(name = "semantic_score")
    private Double semanticScore;

    @Column(name = "audited_at", nullable = false)
    private Instant auditedAt;

    @Column(name = "transcript", nullable = false, columnDefinition = "TEXT")
    private String transcript;

    @Transient
    private boolean newEntity = false;

    protected CallEntity() {
    }

    public CallEntity(
            String callId,
            String customerId,
            String timezone,
            Instant startedAt,
            int duration,
            boolean customerOnDncList,
            Verdict verdict,
            Double semanticScore,
            Instant auditedAt,
            String transcript) {
        this.callId = callId;
        this.customerId = customerId;
        this.timezone = timezone;
        this.startedAt = startedAt;
        this.duration = duration;
        this.customerOnDncList = customerOnDncList;
        this.verdict = verdict;
        this.semanticScore = semanticScore;
        this.auditedAt = auditedAt;
        this.transcript = transcript;
        this.newEntity = true;
    }

    @Override
    public String getId() {
        return callId;
    }

    @Override
    public boolean isNew() {
        return newEntity;
    }

    public String getCallId() { return callId; }
    public String getCustomerId() { return customerId; }
    public String getTimezone() { return timezone; }
    public Instant getStartedAt() { return startedAt; }
    public int getDuration() { return duration; }
    public boolean isCustomerOnDncList() { return customerOnDncList; }
    public Verdict getVerdict() { return verdict; }
    public Double getSemanticScore() { return semanticScore; }
    public Instant getAuditedAt() { return auditedAt; }
    public String getTranscript() { return transcript; }
}
