# AI Voice Agent Safety & Invariant Verification

Automated post-call and streaming policy auditor for AI voice-agent conversations, built for the Yubi Engineering Campus Challenge (Problem 4). Checks ~100,000 calls/day against configurable compliance rules (`config/policy.yaml`), persists deterministic audit verdicts and masked evidence to PostgreSQL, and surfaces violations on a live operator dashboard.

## Architecture

```
  POST /api/calls
  POST /api/demo/generate
           |
           v
  +------------------+      bounded       +-------------------+
  |    CallQueue     | <----------------> |    WorkerPool     |
  | (InMemoryQueue;  |    backpressure    | (N worker threads)|
  |  Kafka-ready IF) |                    +---------+---------+
  +------------------+                              |
                                                    v
  +-----------------------------------------------------------+
  |                        AuditEngine                        |
  |  6 Pure Rules (try/catch) -> Optional SemanticChecker     |
  +-----------------------------------------------------------+
                                                    |
                                                    v  single txn (idempotent)
  +-------------------+      REST / JSON   +-------------------+
  |   PostgreSQL 16   | -----------------> | API & Dashboard   |
  | (calls+violations)|                    | (:8080 + Swagger) |
  +-------------------+                    +-------------------+
```

> **Future Adapters**: `CallQueue` and `SemanticChecker` are narrow interfaces. In a multi-node deployment, `InMemoryCallQueue` swaps for a Kafka consumer/producer adapter partitioned by `callId`, and `HeuristicSemanticChecker` swaps for an async LLM judge without modifying `AuditEngine` or the persistence invariants.

## Quick Start

Requires Docker with Compose v2, `make` and `openssl`. No local JDK is needed.

```bash
make run
```

This single command:
1. builds the image and runs the full test suite inside it (pinned JDK 21; a failing test fails the build),
2. starts PostgreSQL 16 and the app and waits until they are healthy,
3. runs the 100,000-call benchmark and prints throughput, latency and accuracy metrics,
4. leaves the dashboard live.

If port 8080 is busy, use `make run APP_PORT=9090`. PostgreSQL publishes no host port, so a local Postgres cannot clash with it.

- **Dashboard**: http://localhost:8080
- **Swagger UI**: http://localhost:8080/swagger-ui.html

**Credentials.** On first run `make run` writes a `.env` with a random `POSTGRES_PASSWORD` and `AUDIT_API_KEY` (see `.env.example`). Every `/api/**` request needs the header `X-API-Key: <AUDIT_API_KEY>`. The dashboard asks for the key once per browser tab, and Swagger has an **Authorize** button. `/actuator/health` is public. The app will not start with auth enabled and no key set.

**Benchmark isolation.** The benchmark runs in its own `benchmark` PostgreSQL schema and refuses to run in `public`, where real audit data lives. Its calls therefore don't show on the dashboard; only its metrics card does.

**Failed writes.** Database failures are retried with exponential backoff (`AUDIT_RETRY_MAX_ATTEMPTS`, `AUDIT_RETRY_BACKOFF_MS`). A call that still can't be stored goes to the `dead_letter_calls` table (or `/app/data/dlq-fallback.jsonl` if the database itself is down) with its transcript masked. It is never dropped silently.

## Audit Your Own Data

Offline, from a JSON file (no API key needed):

```bash
make audit FILE=samples/calls.json OUT=results/audit-results.json
```

`results/audit-results.json` holds a summary plus one entry per call: `verdict` (`CLEAN`, `VIOLATION` or `NEEDS_REVIEW`), and for each violation its `ruleId`, `severity`, `utteranceIndex`, masked `evidence` and `explanation`. A malformed entry is reported as `NEEDS_REVIEW` with the parse error; it never stops the run.

Through the running service: `POST /api/calls` (one call) or `POST /api/calls/batch` (up to 1,000), with the `X-API-Key` header. Then read results with `GET /api/calls/{id}`.

Input format: a JSON array of calls (see [samples/calls.json](samples/calls.json)):

```json
{
  "id": "call-123",
  "customerId": "cust-1",
  "timezone": "Asia/Kolkata",
  "startedAtUtc": "2026-06-15T05:00:00Z",
  "durationSeconds": 90,
  "customerOnDncList": false,
  "utterances": [
    {"index": 0, "speaker": "AGENT", "offsetSeconds": 2, "text": "This call is being recorded."},
    {"index": 1, "speaker": "CUSTOMER", "offsetSeconds": 8, "text": "Okay."}
  ]
}
```

`speaker` is `AGENT` or `CUSTOMER`, and `timezone` is an IANA zone. `id` may be omitted on the API, which then assigns one.

## Tests

To run only the test suite (inside the same pinned JDK image):

```bash
make test
```

To stop and remove containers and volumes:

```bash
make down
```

## Safety & Persistence Invariants

1. Every submitted call has exactly one stored result (no loss, no duplicates).
2. A call is `CLEAN` only if every rule executed successfully and found zero violations.
3. A call that breaks a hard rule is never `CLEAN`.
4. Every violation records `ruleId`, `severity`, exact evidence, and utterance position.
5. The same input always gives the same output.
6. Malformed, empty, or huge (10k+ utterances) input never crashes the pipeline.
7. Sensitive values (card, Aadhaar, PAN) are masked in stored transcripts, evidence and dead-letter records.

## Project Layout

```
yubi-challenge-voice-audit/
  README.md, SUBMISSION.md, Dockerfile, docker-compose.yml, Makefile, pom.xml
  config/policy.yaml               all rule thresholds, phrases and regexes
  samples/calls.json               sample input for `make audit`
  src/main/resources/db/migration/ Flyway schema migrations
  src/main/java/com/voiceaudit/
    VoiceAuditApplication.java
    model/      Call, Utterance, Speaker, Violation, Severity, Verdict, AuditResult
    policy/     PolicyConfig, PolicyLoader
    rules/      Rule, RuleRegistry, TextNormalizer, impl/ (6 rule classes)
    engine/     AuditEngine
    semantic/   SemanticChecker, HeuristicSemanticChecker, NoOpSemanticChecker
    pipeline/   CallQueue, InMemoryCallQueue, WorkerPool, AuditService
    store/      Call/Violation/DeadLetter entities and repositories
    api/        AuditController, StatsController, DataController, ApiKeyAuthFilter, OpenApiConfig
    cli/        AuditFileRunner (offline `make audit`)
    datagen/    SyntheticCallGenerator, ViolationInjector, LabelledCall
    benchmark/  BenchmarkRunner
  src/main/resources/static/  index.html, app.css, app.js
  tests/java/com/voiceaudit/       rules/, engine/, pipeline/, adversarial/, datagen/, cli/
  tests/resources/                 test configuration (in-memory H2)
```
