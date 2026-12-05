CREATE SEQUENCE IF NOT EXISTS violation_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE IF NOT EXISTS dead_letter_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE IF NOT EXISTS calls (
    call_id VARCHAR(128) PRIMARY KEY,
    customer_id VARCHAR(128) NOT NULL,
    timezone VARCHAR(64) NOT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    duration INT NOT NULL,
    customer_on_dnc_list BOOLEAN NOT NULL DEFAULT FALSE,
    verdict VARCHAR(32) NOT NULL,
    semantic_score DOUBLE PRECISION,
    audited_at TIMESTAMP WITH TIME ZONE NOT NULL,
    transcript TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS violations (
    id BIGINT PRIMARY KEY,
    call_id VARCHAR(128) NOT NULL REFERENCES calls(call_id) ON DELETE CASCADE,
    rule_id VARCHAR(64) NOT NULL,
    severity VARCHAR(32) NOT NULL,
    evidence TEXT NOT NULL,
    utterance_index INT NOT NULL,
    explanation TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS dead_letter_calls (
    id BIGINT PRIMARY KEY,
    call_id VARCHAR(128),
    payload TEXT NOT NULL,
    error_message TEXT NOT NULL,
    failed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_calls_verdict ON calls(verdict);
CREATE INDEX IF NOT EXISTS idx_calls_audited_at ON calls(audited_at DESC);
CREATE INDEX IF NOT EXISTS idx_violations_call_id ON violations(call_id);
CREATE INDEX IF NOT EXISTS idx_violations_rule_id ON violations(rule_id);
CREATE INDEX IF NOT EXISTS idx_violations_severity ON violations(severity);
CREATE INDEX IF NOT EXISTS idx_dlq_failed_at ON dead_letter_calls(failed_at DESC);
