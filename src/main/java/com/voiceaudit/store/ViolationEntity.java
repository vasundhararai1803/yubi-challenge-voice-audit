package com.voiceaudit.store;

import com.voiceaudit.model.Severity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

/**
 * JPA entity representing a single policy violation tied to an audited call.
 */
@Entity
@Table(name = "violations")
public class ViolationEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "violation_seq_gen")
    @SequenceGenerator(name = "violation_seq_gen", sequenceName = "violation_seq", allocationSize = 50)
    private Long id;

    @Column(name = "call_id", nullable = false)
    private String callId;

    @Column(name = "rule_id", nullable = false)
    private String ruleId;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false)
    private Severity severity;

    @Column(name = "evidence", nullable = false, columnDefinition = "TEXT")
    private String evidence;

    @Column(name = "utterance_index", nullable = false)
    private int utteranceIndex;

    @Column(name = "explanation", nullable = false, columnDefinition = "TEXT")
    private String explanation;

    protected ViolationEntity() {
    }

    public ViolationEntity(
            String callId,
            String ruleId,
            Severity severity,
            String evidence,
            int utteranceIndex,
            String explanation) {
        this.callId = callId;
        this.ruleId = ruleId;
        this.severity = severity;
        this.evidence = evidence;
        this.utteranceIndex = utteranceIndex;
        this.explanation = explanation;
    }

    public Long getId() { return id; }
    public String getCallId() { return callId; }
    public String getRuleId() { return ruleId; }
    public Severity getSeverity() { return severity; }
    public String getEvidence() { return evidence; }
    public int getUtteranceIndex() { return utteranceIndex; }
    public String getExplanation() { return explanation; }
}
