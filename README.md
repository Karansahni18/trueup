# TrueUp

**Payment reconciliation and double-entry ledger for small businesses. Built in India, in rupees.**
TrueUp takes in bank statements and Stripe events, records money in a strict double-entry ledger, matches bank lines to ledger lines, explains anything that doesn't match, and lets an AI suggest how to fix it, while a person always makes the final call.

![CI](https://github.com/Karansahni18/trueup/actions/workflows/ci.yml/badge.svg)

## The problem
A business gets paid, and the money lands in its bank days later, minus fees. Bank lines like `UPI-KIRAN ELECTRICALS-QR PAYMENT 8,260.00` or `ACH D-AWS INDIA -3,245.60` have to be tied back to what really happened. Doing this by hand in spreadsheets is slow and error-prone. TrueUp automates the matching, and it is honest about what it can't match.

## What you get
- **A web app**: landing page with a live matching demo, sign-in, onboarding, a dashboard, reconcile, matches, bank lines, accounts and settings. Light and dark themes, works on phones, `Ctrl K` command palette.
- **Sign in without a password**: a one-time code by SMS or email, or Google. A password is optional and can be added later.
- **India first**: rupees with lakh/crore grouping, `+91` by default, GSTIN checked with its checksum, and bank statement exports read the way Indian banks produce them. 35 other countries are supported, each in its own currency.
- **AI that earns its place**: account suggestions that learn from your own past decisions, a proposed new account when none fits, suggestions for every open line in one click, and a written 30-day briefing whose every number is checked against your books.
- **The original engine**: double-entry ledger, Stripe webhook ingestion, two-pass matcher, plain-English exceptions.

## Architecture
```mermaid
flowchart LR
    U["Browser"] -->|"one origin"| W["Web app<br/>React, served by nginx"]
    W -->|"/api"| API["Spring Boot API"]
    Stripe["Stripe"] -->|"signed webhook"| WH["Webhook endpoint<br/>verify signature, store once"]
    WH --> EV[("provider_events")]
    EV -->|"worker: SKIP LOCKED, retries"| LED[("Double-entry ledger")]
    API -->|"statement CSV"| IMP["Statement import<br/>validate, hash, reject duplicates"]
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

A modular monolith in one Spring Boot app, with packages `auth`, `tenant`, `ledger`, `ingestion`, `banking`, `reconciliation`, `ai` and `common`, and a React single-page app in `frontend/`.

### How money flows through the ledger
| Event | Debit | Credit |
|---|---|---|
| Stripe charge succeeded (100.00) | 1100 Payment Processor Clearing | 4000 Sales Revenue |
| Stripe payout paid (96.80) | 1000 Bank | 1100 Clearing |
| Processor fee recorded by a person (3.20) | 5000 Processing Fees | 1100 Clearing |
| Unmatched bank expense, confirmed by a person | chosen expense account | 1000 Bank |

The Clearing account is a "waiting room" for money the processor holds. When everything is explained, it returns to zero.

## Signing in, and how it is protected
There are three ways in. All of them end in the same session.

| Way in | How it works |
|---|---|
| **Phone** | A six-digit code by SMS. Numbers are validated with libphonenumber, must be mobiles, and must be in an allowed country (which also stops people running up an SMS bill on expensive routes). |
| **Email** | A six-digit code by email, or a password if the account has one. |
| **Google** | OAuth 2.0 authorization-code flow with PKCE, `state` and `nonce`. The ID token's signature, issuer, audience, expiry and nonce are all verified before it is trusted. |

A new phone, email or Google account gets a short-lived sign-up ticket and is asked for the business name and country. Nothing is created before that.

**One-time codes** live for 10 minutes, work once, die after 5 wrong guesses, and are stored only as a keyed hash (HMAC-SHA256), so a copy of the database cannot be used to try all million codes. A phone or email can be sent 5 codes an hour, with 30 seconds between them. A code sent for one purpose (sign-in, password reset, adding a contact) is refused for any other.

**Sessions.** The access token is a 15-minute JWT kept only in the page's memory, never in `localStorage`. The refresh token is a random 256-bit value in an `HttpOnly`, `SameSite=Strict` cookie limited to `/api/auth`; the database holds only its SHA-256. It is replaced every time it is used, and if an already-replaced token ever comes back, the session is ended on the assumption that a copy was stolen. Every access token names its session, so signing a device out (from Settings, or by signing out) cuts it off at once instead of when the token expires. Sessions end after 14 idle days or 60 days in total.

**Passwords** are optional. They must be at least 10 characters, not a well-known password, and not built from the person's own email, phone or name. They are hashed with BCrypt (cost 12). Five wrong passwords lock the account for 15 minutes, and an email that has no account behaves exactly the same, so the answer never reveals which emails are registered. A password reset signs every device out.

**Account takeover by early registration is closed.** Anyone can register someone else's email with a password of their choosing. That password never starts working: if the email is later confirmed from a different browser (by code or through Google), the unproven password is removed.

**Cross-site requests.** The few endpoints that read cookies are covered by `SameSite` cookies and by a filter that refuses any state-changing `/api` request whose `Origin` or `Sec-Fetch-Site` shows it came from another site. The web app and the API are served from one origin, so no CORS is enabled at all.

**Headers.** API answers carry `Content-Security-Policy: default-src 'none'`, `X-Frame-Options: DENY`, `nosniff`, `no-referrer`, `no-store` and HSTS. The web container sends a strict policy for the page: scripts, fonts and images only from itself, no inline scripts, no framing.

**A security log.** Sign-ins, failed passwords, lock-outs, new devices and password changes are recorded and shown to the person in Settings.

## What the AI does, and what it is not allowed to do
AI is optional. With it switched off, everything still works, including the first item below.

| Feature | How it works | The guard rail |
|---|---|---|
| **Memory** | When a payee was recorded before, always under the same account, that account is suggested straight away. Payees are recognised by the words in the narration, ignoring reference numbers and UPI/NEFT/IMPS noise. | No model is involved, so it is instant, free and works with AI off. It reads the ledger directly and only ever sees one business's own decisions. If the payee went to different accounts before, it does not decide alone. |
| **Account suggestion** | For a new payee, a model picks an account. It is shown the most similar earlier decisions as hints, and may offer a tidier description. | The model must answer in strict JSON and choose from the accounts it was given, or the answer is thrown away. Bank text and past decisions are fenced as untrusted data. |
| **New account** | If nothing fits (a new business has no "Office Rent"), the model may propose one. | Only a plain category name of the right kind is accepted. The server picks the account code. Nothing is created until a person clicks. |
| **Suggest for all** | One click asks about every open line. | Two lines at a time, 40 seconds in total: slow lines say "ask again" instead of keeping you waiting. A busy model is retried, then a fallback model is asked. |
| **30-day briefing** | The facts (money in and out, biggest cost, largest payment, what is unexplained) are computed by fixed rules and shown as plain sentences. On request a model rewords them into observations. | Every number in the model's answer must be a number it was given. A sentence containing any other number is dropped; if too little survives, the plain facts are shown instead. The model chooses words, never figures. |

In every case the AI only suggests. A person presses Record, and only then is anything written to the ledger. AI calls are limited per business so a stuck page cannot run up a bill.

## Made for India
- **Rupees**: shown as `₹1,23,456.78`, stored as whole paise.
- **Indian bank statements**: the parser finds the table under the account details banks print on top, reads `Narration` / `Particulars`, separate `Withdrawal Amt.` and `Deposit Amt.` columns or a `Dr/Cr` marker, dates like `24/11/2026`, `24-Nov-26` and `24 Nov 2026`, and amounts like `1,23,456.78`, and stops at the summary block. `03/04/2026` is 3 April for an Indian business and 4 March for a US one. A row it cannot fully read is reported with its row number, never silently dropped. See `scripts/sample-bank-statement-india.csv`.
- **GSTIN**: optional, validated including its check character, in the browser as you type and again on the server.
- **SMS through MSG91** (DLT templates) for Indian numbers, Twilio for the rest, or both with `SMS_PROVIDER=auto`.

## Key design decisions
- **Money is stored as whole minor units (`BIGINT`), never floating point,** so there are no rounding errors.
- **The database enforces the accounting rules, not just the Java code.** A deferred constraint trigger rejects any journal entry whose debits and credits don't balance. Posted entries can't be changed (immutability triggers), and composite foreign keys on `(tenant_id, id)` make it impossible to link one business's rows to another's.
- **Tenant isolation comes only from the verified JWT,** never from request data. Another business's records answer `404`, as if they don't exist.
- **Webhooks are verified on the raw bytes** with HMAC-SHA256, a constant-time comparison and a 5-minute replay window. They are stored with `INSERT ... ON CONFLICT DO NOTHING`, so retries can't double-count a payment, even when 10 copies arrive at the same instant (there is a test for this).
- **The events table is the queue.** A worker claims events with `FOR UPDATE SKIP LOCKED`, takes a time-limited lease, retries failures and marks an event `DEAD` after 5 attempts.
- **The matcher never guesses.** It is a pure function with two passes: (1) the bank reference appears in the ledger description *and* the amount is equal, then (2) the same amount within 3 days, accepted only if the pairing is unique both ways. Ambiguous cases are left for a person.
- **Exceptions explain themselves in plain English** using fixed rules, so the app is fully useful with no AI at all.
- **AI only suggests, it never writes to the ledger.** See "What the AI does" above for the rule each feature is held to.
- **One key per job.** The application secret is never used directly for more than signing access tokens. Separate keys are derived from it for hashing codes and for sealing cookies (AES-256-GCM, with the purpose bound in, so a cookie sealed for one job is useless for another).

## Tech stack
**Backend:** Java 21, Spring Boot 4.1, Spring Security with JWT (JJWT), Spring Data JPA (Hibernate 7), PostgreSQL 17 with pgvector, Flyway, libphonenumber, Apache Commons CSV, JUnit 5, Mockito, AssertJ, Testcontainers.
**Frontend:** React 19, TypeScript, Vite, hand-written CSS, self-hosted fonts. No UI library, no analytics, no requests to other sites.
**Running it:** Docker and Docker Compose, nginx, GitHub Actions. Redis is provisioned for upcoming features but not used yet.

## Run it locally
You need Docker (Docker Desktop on Windows or macOS).

```bash
git clone https://github.com/Karansahni18/trueup.git
cd trueup
cp .env.example .env        # then fill in the values (PowerShell: Copy-Item .env.example .env)
```

### Everything in Docker
Set `APP_BASE_URL=http://localhost:3000` in `.env`, then:

```bash
docker compose -f docker-compose.yml -f docker-compose.app.yml up --build -d
```

Open **http://localhost:3000**. The first build downloads Java and Node and takes a few minutes. Flyway creates and upgrades the schema on start-up. The API itself is also reachable at `http://localhost:8081` (for example `/actuator/health`); port 8080 is left free for running the backend from source.

### For development
Keep `APP_BASE_URL=http://localhost:5173` in `.env`, then:

```bash
docker compose up -d                 # the database
cd backend && ./mvnw spring-boot:run # API on :8080
cd frontend && npm install && npm run dev   # web app on :5173
```

Open **http://localhost:5173**, the same address as `APP_BASE_URL`: the Google redirect and the cross-site check are both tied to it.

### Trying it without an SMS or email account
With no provider configured, codes are written to the server log instead of being sent. With `AUTH_DEV_ECHO_CODES=true` the sign-in page also shows the code, marked "Development mode". That switch does nothing once a real provider is configured, and must be `false` in production.

### Turning on the real things
| What | Set in `.env` |
|---|---|
| SMS in India | `SMS_PROVIDER=msg91`, `MSG91_AUTH_KEY`, `MSG91_TEMPLATE_ID` (a DLT-approved template with one variable, named by `MSG91_CODE_VARIABLE`) |
| SMS elsewhere | `SMS_PROVIDER=twilio`, `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN`, `TWILIO_FROM` |
| Email | `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, `MAIL_FROM` |
| Google | `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`. In Google Cloud Console create an OAuth client of type "Web application" and add `<APP_BASE_URL>/api/auth/google/callback` as an authorised redirect URI |
| AI features | `AI_ENABLED=true`, `AI_API_KEY` (a Google AI Studio key works with the defaults). Optional: `AI_MODEL`, and `AI_FALLBACK_MODEL` for when the first model is busy |
| Stripe worker | `TRUEUP_EVENTS_WORKER_ENABLED=true` |

In production, serve the site over HTTPS and set `APP_BASE_URL` to the `https://` address: cookies then become `Secure` automatically.

## API overview
| Method | Path | What it does |
|---|---|---|
| GET | `/api/auth/config` | What the sign-in page needs: countries, whether Google is on |
| POST | `/api/auth/code/request` | Send a one-time code by `sms` or `email` (sign-in or password reset) |
| POST | `/api/auth/code/verify` | Check a code: signs in, or starts a sign-up |
| GET, POST | `/api/auth/signup` | Who is half-way through signing up; finish with business name and country |
| GET | `/api/auth/google/start`, `/callback` | Google sign-in |
| POST | `/api/auth/register`, `/login` | Email and password |
| POST | `/api/auth/password/reset` | Set a new password with an emailed code |
| POST | `/api/auth/refresh`, `/logout` | Swap the refresh cookie for a new access token; sign out |
| GET | `/api/me` | Who am I, and my business |
| PATCH | `/api/account/profile`, `/business` | Change my name; change the business name and GSTIN (owner only) |
| POST | `/api/account/password` | Change or set a password |
| POST | `/api/account/contact/code`, `/verify` | Add a phone or email to my account |
| GET, DELETE | `/api/account/sessions` | My signed-in devices; sign one out |
| GET | `/api/account/activity` | My security log |
| GET, POST | `/api/accounts` | List accounts, add an EXPENSE or REVENUE account |
| POST | `/webhooks/stripe/{webhookKey}` | Receive a signed Stripe event (public, signature-checked) |
| POST | `/api/bank-imports?filename=` | Upload a CSV statement |
| GET | `/api/bank-transactions` | Latest bank lines |
| POST | `/api/reconciliation/run` | Match unmatched bank lines to ledger lines |
| GET | `/api/reconciliation/matches` | All matches with their rule and confidence |
| GET | `/api/reconciliation/exceptions` | Unmatched lines with reasons |
| GET | `/api/reconciliation/exceptions/bank/{id}/suggestion` | Account suggestion, from history or AI |
| POST | `/api/reconciliation/exceptions/suggestions` | Suggestions for up to 25 open lines at once |
| GET | `/api/insights/briefing?ai=` | The 30-day briefing: plain facts, or reworded by AI |
| POST | `/api/reconciliation/exceptions/bank/{id}/record` | Post the entry and match it (a person's decision) |
| GET | `/api/reconciliation/clearing` | What is still waiting in Clearing |
| POST | `/api/reconciliation/clearing/fees` | Record processor fees out of Clearing |
| GET | `/actuator/health` | Health check (`503` if the database is down) |

Errors use the standard Problem Details JSON format (`application/problem+json`). Too many attempts answer `429` with a `Retry-After` header.

## Testing
300+ automated tests: unit tests for the rules, plus integration tests that start the real app against a real PostgreSQL in Docker (Testcontainers). They cover tenant isolation on every endpoint, concurrent duplicate webhooks, ledger rules enforced by the database, AI failure, prompt-injection and invented-number cases, suggestions learning from recorded decisions without crossing between businesses, and the sign-in flows over real HTTP: codes that expire, run out of guesses and work once, refresh-token rotation and reuse detection, sign-out taking effect immediately, lock-out, the early-registration takeover, the Google round trip (state, nonce and PKCE, against a stand-in for Google), cross-site requests being refused, and Indian bank statement formats.

```bash
cd backend && ./mvnw verify          # needs Docker running
cd frontend && npm run lint && npm run build
```

## Known limitations
- **AI depends on the provider's mood.** It has been run against a live Gemini model, which was slow and intermittently refusing requests at the time; the retries, fallback model and time limit exist because of that. Memory covers repeat payees without it.
- **Not exercised against live providers.** The MSG91, Twilio, SMTP and Google code paths are written to those services' documented APIs and the Google flow is tested against a stand-in, but none has been run against the real service with real credentials yet. Do that before relying on them.
- **Rate limits are kept in memory**, which is right for one server. The limits that matter most (codes per hour, attempts per code, account lock-out) are in the database and hold across servers; the per-address limits would need Redis.
- No CAPTCHA, no passkeys, and no second factor on top of a password yet.
- One owner per business: there is no way to invite teammates, so the `MEMBER` role is not used yet.
- Stripe has been tested with locally signed events, not live Stripe test mode. Refunds and disputes are not handled, fees are entered by hand, and there is no screen to set up a Stripe connection yet. Indian gateways such as Razorpay are not integrated; their settlements are simply bank lines.
- Webhook signing secrets are stored unencrypted.
- Re-uploading the exact same statement is rejected, but overlapping statements can create duplicate lines. No pagination or "undo match" yet. One currency per business.
- The interface is in English only.

## Roadmap
Teammates and roles, a Stripe and Razorpay connection screen, passkeys, Hindi, cloud deployment, and pgvector so that memory can recognise payees by meaning as well as by matching words.

## Author
Karan Sahni, [github.com/Karansahni18](https://github.com/Karansahni18)
