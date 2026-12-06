# Submission Header: Problem 4 – AI Voice Agent Safety & Invariant Verification

- **Candidate Name:** Vasundhara Rai
- **Institution & Roll Identifier:** Vellore Institute of Technology | 23BCE0309
- **GitHub Repository Link:** https://github.com/vasundhararai1803/yubi-challenge-voice-audit
- **Target Commit Hash:** dd4c73f

---

## 1. Problem Definition
AI voice agents placing ~100,000 collection calls a day create regulatory risk if they call outside permitted hours, skip the recording disclosure, abuse or threaten, read out card/Aadhaar/PAN numbers, make unauthorised promises, or keep pitching after a Do-Not-Call request. We built the **auditor**: it checks every call against `config/policy.yaml`, stores a deterministic verdict with masked evidence, never loses a call, and surfaces violations for review.

## 2. Solution Approach with Use Case
1. Calls arrive via the API-key-protected REST API, or offline via `make audit FILE=calls.json`.
2. Payloads are validated; a bounded queue applies backpressure (HTTP 503 when full).
3. Workers run six deterministic rules; an optional local semantic scorer can only escalate a clean call to `NEEDS_REVIEW`.
4. Verdict, masked transcript and evidence are written in one idempotent transaction; failures retry, then dead-letter.
5. Operators filter flagged calls on the dashboard and inspect highlighted transcripts.

**Trade-off:** rules instead of an LLM judge on the hot path: deterministic, auditable and cheap, with precision 1.0 on synthetic data, at the cost of recall on unseen paraphrases (§6).

## 3. User Interface Design
Dependency-free dashboard: KPIs, rule/severity charts, filterable review table and a transcript drawer highlighting offending utterances. Swagger documents the API.

## 4. System Architecture & Technical Approach
```
API/file → validation → bounded queue → worker pool (batches, retry)
  → AuditEngine (6 pure rules → optional SemanticChecker)
  → AuditService (masking, idempotent txn | dead-letter) → PostgreSQL 16
```
Each verdict is a pure function `f(call, policy)`. Rules are stateless, precompiled from YAML at startup. Text is NFKC-normalised and de-obfuscated (spacing, leetspeak, elongation); clause splitting scopes negation. Cards need Luhn plus a valid issuer prefix; Aadhaar needs Verhoeff. Phrases are config; the logic is normalisation, checksums and negation scoping. Writes use JDBC batches; the queue sits behind an interface ready for Kafka.

## 5. Invariants, Concurrency & Edge Conditions
Verified by unit, integration and `jqwik` property tests in `tests/`:
1. Every accepted call ends as exactly one stored result or one dead-letter record: never dropped, never duplicated.
2. `CLEAN` only if every rule ran and found nothing; a rule exception forces `NEEDS_REVIEW`.
3. Semantic scoring never downgrades a `VIOLATION`.
4. Every violation records rule, severity, evidence and utterance index.
5. Same input gives the same output, regardless of rule order.
6. Null, malformed, NUL-byte, over-long and 10,000-utterance inputs never crash the pipeline.
7. Card/Aadhaar/PAN numbers never reach storage or the API unmasked.

Adversarial tests: obfuscated abuse, negation, quoting, customer profanity, cards with expiry dates, Luhn-valid loan numbers, DNC paraphrases, redelivered batches, database outage, poisoned records.

## 6. Empirical Benchmarks & Performance Metrics
`make run`, `seed=42`, 100,000 calls (80% clean incl. hard negatives; 40% of violations from a separate paraphrase file), queue → workers → PostgreSQL.
- **Environment:** 10 CPUs, Java 21.0.5, 1.5 GB heap, 10 workers, PostgreSQL 16.6, Docker on macOS.
- **Performance:** `10,913 calls/s` (9.16 s wall); latency p50 `918 ms`, p95 `1,395 ms`, p99 `1,637 ms`, dominated by queueing behind the 10k burst.
- **Accuracy (synthetic data):** precision `1.0000`, recall `0.9353`, F1 `0.9666` (TP 18,686, FP 0, FN 1,293, TN 80,021).
- **Per rule (P/R):** hours, disclosure, sensitive data, DNC `1.00/1.00`; abuse `1.00/0.77`; promises `1.00/0.84`.
- **Cold `make run`** (build, 42 tests, benchmark): ~104 s.
- **Caveat:** the paraphrase file has only 3–5 phrases per rule, so real out-of-sample recall will be lower.

## 7. Trade-Off Analysis & Scalability Limits
- **Precision vs recall:** phrase rules hit no benign words in our tests, but miss novel paraphrases. Remedy: an async LLM/embedding judge behind `SemanticChecker`, allowed only to escalate.
- **At 10× (1M calls/day):** the in-memory queue (volatile, single node) and the single PostgreSQL primary are the bottlenecks. Remedy: Kafka partitioned by `callId`, stateless worker replicas, time-partitioned tables, `COPY` inserts, dashboard read replicas.

## 8. AI Assistance Audit Log
- **Tools:** Antigravity (IDE assistant) while I built the base system; Claude Code afterwards for review, packaging and tests.
- **Bug 1, false positives:** AI-generated "typo" matching (edit distance 1) flagged "chief" as "thief", "closer" as "loser" and "pitch" as "bitch", all as CRITICAL abuse, while the synthetic benchmark still showed precision 1.0. Diagnosed by probing realistic sentences; fixed by removing edit-distance matching and adding a regression test.
- **Bug 2, silent data loss:** generated persistence code treated every integrity error as a duplicate. On PostgreSQL, calls with over-long ids or NUL bytes were accepted (HTTP 202) and silently discarded; H2 tests hid it. Fixed with a duplicate-specific SQLState check, input validation, retries and a dead-letter table, all covered by tests.
