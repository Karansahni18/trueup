# TrueUp

**Payment reconciliation and double-entry ledger for small businesses.**
TrueUp takes in Stripe events and bank statements, records money in a strict double-entry ledger, matches bank lines to ledger lines, explains anything that doesn't match, and lets an AI suggest how to fix it, while a person always makes the final call.

![CI](https://github.com/Karansahni18/trueup/actions/workflows/ci.yml/badge.svg)

## The problem
A business gets paid through Stripe, and the money lands in its bank days later, minus fees. Bank lines like `STRIPE TRANSFER 96.80` or `AWS EMEA SARL -12.30` have to be tied back to what really happened. Doing this by hand in spreadsheets is slow and error-prone. TrueUp automates the matching, and it is honest about what it can't match.

## Architecture
```mermaid
flowchart LR
    Stripe["Stripe"] -->|"signed webhook"| WH["Webhook endpoint<br/>verify signature, store once"]
    WH --> EV[("provider_events")]
    EV -->|"worker: SKIP LOCKED, retries"| LED[("Double-entry ledger")]
    CSV["Bank statement CSV"] -->|"upload"| IMP["Statement import<br/>validate, hash, reject duplicates"]
    IMP --> BT[("bank_transactions")]
    BT --> M["Matcher<br/>1. reference + amount<br/>2. amount + date, unique only"]
    LED --> M
    M --> MT[("reconciliation_matches")]
    M --> EX["Exceptions<br/>plain-English reasons"]
    EX -->|"optional"| AI["AI suggestion<br/>validated, never writes"]
    AI --> P["Person confirms"]
    EX --> P
    P -->|"post entry + MANUAL match"| LED
```

A modular monolith in one Spring Boot app, with packages `auth`, `tenant`, `ledger`, `ingestion`, `banking`, `reconciliation`, `ai` and `common`.

### How money flows through the ledger
| Event | Debit | Credit |
|---|---|---|
| Stripe charge succeeded (100.00) | 1100 Payment Processor Clearing | 4000 Sales Revenue |
| Stripe payout paid (96.80) | 1000 Bank | 1100 Clearing |
| Stripe fee recorded by a person (3.20) | 5000 Processing Fees | 1100 Clearing |
| Unmatched bank expense, confirmed by a person | chosen expense account | 1000 Bank |

The Clearing account is a "waiting room" for money Stripe holds. When everything is explained, it returns to zero.

## Key design decisions
- **Money is stored as whole minor units (`BIGINT` cents), never floating point,** so there are no rounding errors.
- **The database enforces the accounting rules, not just the Java code.** A deferred constraint trigger rejects any journal entry whose debits and credits don't balance. Posted entries can't be changed (immutability triggers), and composite foreign keys on `(tenant_id, id)` make it impossible to link one business's rows to another's.
- **Tenant isolation comes only from the verified JWT,** never from request data. Another business's records answer `404`, as if they don't exist.
- **Webhooks are verified on the raw bytes** with HMAC-SHA256, a constant-time comparison and a 5-minute replay window. They are stored with `INSERT ... ON CONFLICT DO NOTHING`, so Stripe retries can't double-count a payment, even when 10 copies arrive at the same instant (there is a test for this).
- **The events table is the queue.** A worker claims events with `FOR UPDATE SKIP LOCKED`, takes a time-limited lease, retries failures and marks an event `DEAD` after 5 attempts. This avoids the "saved to the database but lost on the way to the queue" problem of a separate message broker.
- **The matcher never guesses.** It is a pure function with two passes: (1) the bank reference appears in the ledger description *and* the amount is equal, then (2) the same amount within 3 days, accepted only if the pairing is unique both ways. Ambiguous cases are left for a person. Unique constraints on both sides of a match are the safety net if two runs happen at once.
- **Exceptions explain themselves in plain English** using fixed rules, so the app is fully useful with no AI at all.
- **AI only suggests, it never writes to the ledger.**
  - The bank description is treated as untrusted input. It is fenced inside a data block, and characters that could fake the block's end are removed.
  - The model must answer in strict JSON and pick an account from the list it was given, or its answer is thrown away.
  - No database transaction is held open while the AI is called.
  - The provider sits behind an interface and uses the common OpenAI-compatible API, so it can be switched with configuration alone.
- **Stripe fees are recorded by a person** because the payment events used here don't carry the fee. The app shows what is still in Clearing and won't let you record more than is there.

## Tech stack
Java 21, Spring Boot 4.1, Spring Security with JWT (JJWT), Spring Data JPA (Hibernate 7), PostgreSQL 17 with pgvector, Flyway migrations, Apache Commons CSV, JUnit 5, Mockito, AssertJ, Testcontainers, Docker and Docker Compose, GitHub Actions. Redis is provisioned for upcoming features but not used yet.

## Run it locally
You need Docker (Docker Desktop on Windows or macOS).

```bash
git clone https://github.com/Karansahni18/trueup.git
cd trueup
cp .env.example .env        # then fill in the values (PowerShell: Copy-Item .env.example .env)
docker compose -f docker-compose.yml -f docker-compose.app.yml up --build -d
curl http://localhost:8080/actuator/health    # {"status":"UP",...}
```

The first build downloads Java and libraries and takes a few minutes. Flyway creates the schema on start-up.

**Optional AI suggestions:** set `AI_ENABLED=true` and `AI_API_KEY` in `.env` (a Google AI Studio key works with the default settings). `AI_MODEL`, `AI_BASE_URL`, `AI_REASONING_EFFORT` and `AI_TIMEOUT_SECONDS` are also configurable. Without a key, the app works normally and says suggestions are switched off.

**Processing Stripe events in the background** is off by default. Set `TRUEUP_EVENTS_WORKER_ENABLED=true` to turn the worker on.

## Try it
Use made-up data only. The sample statements live in `scripts/`.

```bash
# 1. Register a business (creates its default chart of accounts) and log in
curl -s -X POST localhost:8080/api/auth/register -H "Content-Type: application/json" \
  -d '{"businessName":"Demo Shop","email":"demo@example.test","password":"Str0ngPass!"}'
TOKEN=$(curl -s -X POST localhost:8080/api/auth/login -H "Content-Type: application/json" \
  -d '{"email":"demo@example.test","password":"Str0ngPass!"}' | jq -r .accessToken)

# 2. Add an expense category and upload a bank statement
curl -s -X POST localhost:8080/api/accounts -H "Authorization: Bearer $TOKEN" -H "Content-Type: application/json" \
  -d '{"code":"5200","name":"Operating Expenses","type":"EXPENSE"}'
curl -s -X POST "localhost:8080/api/bank-imports?filename=demo.csv" -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: text/csv" --data-binary @scripts/sample-bank-statement-2.csv

# 3. Match, then see what is left and why
curl -s -X POST localhost:8080/api/reconciliation/run -H "Authorization: Bearer $TOKEN"
curl -s localhost:8080/api/reconciliation/exceptions -H "Authorization: Bearer $TOKEN"

# 4. Ask the AI about one line, then confirm it yourself (use an id from step 3)
curl -s localhost:8080/api/reconciliation/exceptions/bank/<id>/suggestion -H "Authorization: Bearer $TOKEN"
curl -s -X POST localhost:8080/api/reconciliation/exceptions/bank/<id>/record -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" -d '{"accountCode":"5200","description":"AWS hosting"}'
```

## API overview
| Method | Path | What it does |
|---|---|---|
| POST | `/api/auth/register` | Create a business, its owner and its default accounts |
| POST | `/api/auth/login` | Get a JWT |
| GET | `/api/me` | Who am I |
| GET, POST | `/api/accounts` | List accounts, add an EXPENSE or REVENUE account |
| POST | `/webhooks/stripe/{webhookKey}` | Receive a signed Stripe event (public, signature-checked) |
| POST | `/api/bank-imports?filename=` | Upload a CSV statement (`date,description,amount,reference`) |
| GET | `/api/bank-transactions` | Latest bank lines |
| POST | `/api/reconciliation/run` | Match unmatched bank lines to ledger lines |
| GET | `/api/reconciliation/matches` | All matches with their rule and confidence |
| GET | `/api/reconciliation/exceptions` | Unmatched lines with reasons |
| GET | `/api/reconciliation/exceptions/bank/{id}/suggestion` | AI account suggestion |
| POST | `/api/reconciliation/exceptions/bank/{id}/record` | Post the entry and match it (a person's decision) |
| GET | `/api/reconciliation/clearing` | What is still waiting in Clearing |
| POST | `/api/reconciliation/clearing/fees` | Record processor fees out of Clearing |
| GET | `/actuator/health` | Health check (`503` if the database is down) |

Errors use the standard Problem Details JSON format (`application/problem+json`).

## Testing
200+ automated tests: unit tests for the rules, plus integration tests that start the real app against a real PostgreSQL in Docker (Testcontainers). They cover tenant isolation on every endpoint, concurrent duplicate webhooks, ledger rules enforced by the database, and AI failure, timeout and prompt-injection cases using a fake AI. Each feature was also checked by deliberately breaking it and confirming that the expected tests fail.

```bash
cd backend
./mvnw verify      # needs Docker running
```

## Known limitations
- No role checks yet: every logged-in user of a business can do everything.
- Stripe has been tested with locally signed events, not live Stripe test mode. Refunds and disputes are not handled, and fees are entered by hand.
- One bank CSV format (ISO dates, plain decimals, UTF-8). Re-uploading the exact same file is rejected, but overlapping statements can create duplicate lines.
- Webhook signing secrets are stored unencrypted, and there is no API to set up a Stripe connection yet.
- No login rate limiting, pagination or "undo match" yet. One currency per business.
- No web UI yet. The API is the product for now.

## Roadmap
React dashboard, cloud deployment, the hardening items above, and using pgvector so the AI can learn from your past confirmations.

## Author
Karan Sahni, [github.com/Karansahni18](https://github.com/Karansahni18)