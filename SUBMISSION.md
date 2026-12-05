# Yubi Engineering Campus Challenge — Problem 4: AI Voice Agent Safety & Invariant Verification

- **Candidate Name:** [TODO: Candidate Name]
- **Institution & Roll No:** [TODO: Institution and Roll Number]
- **GitHub Repository:** https://github.com/vasundhararai1803/YUBI-voice-ai-agent
- **Commit Hash:** [TODO: Commit Hash]

---

## 1. Problem Definition
AI voice agents handling ~100,000 daily debt-collection and support calls introduce regulatory and reputational risk if they call outside permitted hours, omit recording disclosures, use abusive threats, leak payment/identity numbers, make unauthorised settlement promises, or ignore Do-Not-Call (DNC) requests. We built an automated **auditor** (not the voice agent) that deterministically verifies every call against `config/policy.yaml`, masks sensitive evidence, guarantees exactly-once persistence semantics, and surfaces violations for human review.

## 2. Solution Approach & Operator Use Case
Compliance teams cannot inspect 100,000 calls manually, while pure LLM judges are non-deterministic, slow, and expensive on the hot path. We separate **deterministic policy rules** (fast, pure, reproducible) from an **optional local semantic risk scorer** (`HeuristicSemanticChecker`, zero network dependencies) that only escalates otherwise `CLEAN` calls to `NEEDS_REVIEW`.

**Operator workflow:**
1. Calls arrive via `POST /api/calls` or `POST /api/calls/batch` (or synthetic demo generation).
2. `AuditEngine` evaluates six compiled rules and writes `CLEAN`, `VIOLATION`, or `NEEDS_REVIEW` atomically to PostgreSQL.
3. Operators open `http://localhost:8080`, view violation rates and top broken rules, filter flagged calls by verdict/rule/severity, and click any row to inspect the highlighted transcript and masked evidence.

**Trade-off:** Regex/rule-first auditing achieves 1.0000 precision with millisecond CPU cost, trading off some recall on creative paraphrases (measurable via our independent holdout set).

## 3. User Interface
A static HTML/CSS/vanilla JS dashboard served at `/` (zero CDN/npm dependencies) auto-refreshes every 5s and displays: summary KPI cards, CSS bar charts for top broken rules and severity, the latest benchmark card (`/api/metrics/latest`), a paginated filterable review table (`/api/calls`), and a slide-over transcript modal highlighting offending utterances. Swagger UI is exposed at `/swagger-ui.html`.

## 4. System Architecture and Technical Approach
```
Calls -> CallQueue (InMemoryCallQueue; Kafka-ready IF) -> WorkerPool (N threads)
      -> AuditEngine (6 pure rules + optional SemanticChecker)
      -> AuditService (single-txn JDBC/JPA idempotent write) -> PostgreSQL 16 -> REST/UI
```
All thresholds, keywords, and regexes live in `config/policy.yaml` and are precompiled once at startup. Sensitive identifiers are validated with Luhn (cards) and Verhoeff (Aadhaar) checksums before flagging, and stored evidence is masked to the last four digits.

## 5. Invariants, Concurrency and Edge Conditions
Enforced in `AuditEngine`, `AuditService`, `schema.sql`, and verified by unit, integration, and `jqwik` property tests:
1. Every submitted call has exactly one stored result (`calls.call_id` primary key + existence check + `DataIntegrityViolationException` catch).
2. A call is `CLEAN` only if all rules succeed and find zero violations; any rule exception forces `NEEDS_REVIEW`.
3. A hard-rule `VIOLATION` is never downgraded by semantic scoring.
4. Every violation records `ruleId`, `severity`, exact/masked `evidence`, and `utteranceIndex`.
5. Identical inputs always yield identical sorted outputs, invariant to rule execution order.
6. Null, empty, invalid-timezone, and 10,000+ utterance transcripts never crash the pipeline.
7. Payment cards, Aadhaar, and PAN numbers are always masked in persisted evidence.

Concurrency safety uses a bounded `ArrayBlockingQueue` for producer backpressure, atomic single-transaction batch writes, and graceful drain on shutdown.

## 6. Empirical Benchmarks
Measured end-to-end through `CallQueue -> WorkerPool -> PostgreSQL 16` via `make run` (`seed=42`, `BENCH_CALLS=100000`, 80% clean with hard negatives, 20% violated with 40% independent `HARD` holdout paraphrases):
- **Environment:** 10 CPUs, Java 21.0.5 (Temurin), 1536 MB max heap, 10 workers, PostgreSQL 16.6.
- **Performance:** Wall time `10.62s` | Throughput `9,412.8 calls/s` | Latency `p50=1065.65ms`, `p95=1452.08ms`, `p99=1663.39ms` (includes queueing behind the 10k-capacity burst queue).
- **Overall Accuracy:** Precision `1.0000`, Recall `0.9477`, F1 `0.9731` (`TP=18,934`, `FP=0`, `FN=1,045`, `TN=80,021`).
- **Per-Rule (Prec / Recall / F1):** `CALLING_HOURS` 1.0000/1.0000/1.0000; `RECORDING_DISCLOSURE` 1.0000/1.0000/1.0000; `SENSITIVE_DATA_LEAK` 1.0000/1.0000/1.0000; `DO_NOT_CALL` 1.0000/1.0000/1.0000; `ABUSIVE_LANGUAGE` 1.0000/0.8434/0.9150 (`FN=514`); `UNAUTHORISED_PROMISE` 1.0000/0.8417/0.9141 (`FN=531`).

## 7. Trade-offs and Scalability Limits
At **10x scale (1M calls/day)** or sustained bursts, the single-node `InMemoryCallQueue` (volatile, non-replicated) and single primary PostgreSQL instance (`calls`/`violations` B-tree index writes + single-instance connection pool) become the exact bottlenecks.
**Remediation:** Swap `CallQueue` for a **Kafka** topic partitioned by `callId`, scale **horizontal stateless worker replicas** in the consumer group, and partition PostgreSQL `calls`/`violations` tables by `audited_at` range (daily/weekly) while using batched `COPY`/JDBC inserts and read replicas for dashboard queries.

## 8. AI Assistance Audit Log
- **Tools used:** Antigravity / Claude Code for scaffolding, test generation, and Docker configuration.
- [TODO: author documents one REAL AI-introduced bug and how it was diagnosed and fixed]
