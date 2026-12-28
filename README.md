# CaseLine AI

A voice-first investigation workspace: retrieve a case, explain its recorded evidence, ask for exact
yearly counts, and explicitly confirm an escalation to the Fraud Operations review queue.

**Hackathon MVP in development.** Includes a local rehearsal, authenticated React console, PostgreSQL
persistence, Twilio ConversationRelay endpoints, and Ollama/OpenAI/Gemini intent adapters. A real provider-backed
call and public server deployment still require verification. Local rehearsal is **not** a Twilio call
and does **not** use an AI model. This is not a production fraud platform.

## Quick Start

With Docker Engine and Compose:

```bash
docker compose up --build -d
```

Open **http://127.0.0.1:8280**. Console and API share one origin.

| Local-only account | Password | Permissions |
| --- | --- | --- |
| `operator` | `practice-only-change-me` | Read cases, propose and confirm escalations |
| `viewer` | `read-only-change-me` | Read cases, evidence, statistics and audit |

These are loopback-only rehearsal defaults, not credentials for a public server. Set distinct strong
passwords before deployment. The app rejects these defaults when secure cookies are enabled.
Compose does not publish PostgreSQL to the host.

Stop without deleting the database: `docker compose down`. **Do not add `-v`** unless you intend to
delete the volume. Use another open case or an isolated Compose project to repeat a demonstration.

### Without Docker

Prerequisites: Java 21 and Node 22.12+ (or another Vite-supported version).

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 21) # macOS
bash scripts/build.sh
"$JAVA_HOME/bin/java" -jar backend/target/caseline-api.jar
```

The standalone JAR uses a file-backed H2 database under `.local/`. Docker uses PostgreSQL 17.
For frontend development run the API and `npm --prefix frontend run dev`; the console is then at
http://127.0.0.1:5200 with an API proxy to port 8280. Never expose Vite publicly.

## Demonstrate the Workflow

1. Sign in as operator, open CL-1006, and inspect its two evidence sources.
2. Open Assistant and ask **What is the latest case?**
3. Ask **Why was this case flagged?** The answer cites recorded evidence, not a new fraud verdict.
4. Ask **How many confirmed fraud cases came from ATM this year?** Counts come from parameterized SQL.
5. Ask **Escalate this case**. The proposal alone does not change its status.
6. Say or select **Confirm escalation** within two minutes. Inspect Review queue and Audit trail.
7. Repeating confirmation must not create another escalation. A viewer cannot perform the write.

Six entirely synthetic cases are seeded once when `CASELINE_DEMO=true` and the database is empty.
Dates are relative to initial seeding, in UTC. Amounts are fictional GBP amounts. No OEFMS code,
financial dataset, real customer information, credentials or recordings are included.

## Where the AI Runs

```text
Investigator -> signed-in console -> one-time telephone access code
Telephone -> Twilio Voice + DTMF access gate -> ConversationRelay (speech/text conversion)
          -> signed WSS -> Java conversation service
          -> local Ollama OR OpenAI Responses OR Gemini generateContent (structured intent)
          -> allowlisted case/count/propose operation -> database-backed answer
          -> ConversationRelay -> spoken reply
Explicit confirmation -> version-checked database update + audit -> operator console
```

The pretrained model maps questions into a small validated intent schema. It does not receive the
database, produce SQL, supply count values, confirm actions, or decide fraud outcomes. Evidence
explanations are assembled from stored evidence and source IDs. AI provides natural-language intent;
Twilio provides telephone and speech services. No training, embeddings or RAG pipeline is claimed.

`CASELINE_AI_LIVE=false` uses a limited deterministic rehearsal parser. With `true`, provider failures
are reported as unavailable; the app never silently labels rehearsal as live AI or switches to a paid
provider. All three adapters have fixture tests. `LIVE_AI` includes local Ollama inference and is not
proof of a working telephone call. Actual model availability and latency must be checked on each host.

### Local AI Without a Paid Model API

Reuse an existing Ollama installation and model store. The local setup uses
`qwen3:4b-instruct-2507-q4_K_M`; no training or API key is required. Set `AI_PROVIDER=ollama`,
`AI_MODEL=qwen3:4b-instruct-2507-q4_K_M` and `CASELINE_AI_LIVE=true` in your private `.env`
after testing the installed model. Keep `CASELINE_VOICE_ENABLED=false` until Twilio setup is complete.
See [Ollama setup and the opt-in model test](docs/PROVIDER_SETUP.md#local-ollama-no-paid-model-api).
Local inference uses your hardware; Twilio telephony/speech and hosting remain separate costs.

## Configuration

Follow [provider setup](docs/PROVIDER_SETUP.md) and [deployment](docs/DEPLOYMENT.md).
Keep secrets in a local/server .env or secret manager, never Git, screenshots or chat.

| Variable | Purpose |
| --- | --- |
| CASELINE_DEMO | Seed fictional data on an empty database; not an authentication bypass |
| CASELINE_AI_LIVE | Real model intent extraction |
| CASELINE_VOICE_ENABLED | Signed Twilio endpoints and access codes |
| CASELINE_PUBLIC_BASE_URL | Exact public HTTPS origin for signature verification |
| TWILIO_ACCOUNT_SID / TWILIO_AUTH_TOKEN / TWILIO_PHONE_NUMBER | Account owning the voice number |
| AI_PROVIDER / AI_MODEL / AI_API_KEY | ollama, openai or gemini; model ID; key needed only for cloud providers |
| OLLAMA_BASE_URL | Local/private Ollama origin; blank uses JAR loopback or Docker Desktop host |
| CASELINE_OPERATOR_PASSWORD / CASELINE_VIEWER_PASSWORD | Distinct passwords, 16+ characters on HTTPS |
| DATABASE_URL / DATABASE_USER / DATABASE_PASSWORD | JDBC settings; Compose supplies URL/user |
| SESSION_COOKIE_SECURE | true behind HTTPS, mandatory for live voice |

Preflight works without a database or HTTP server:

```bash
java -jar backend/target/caseline-api.jar --preflight
java -jar backend/target/caseline-api.jar --preflight --check-providers
# Full live-server configuration check, still offline:
java -jar backend/target/caseline-api.jar --preflight --deployment
```

The second command makes opt-in read-only metadata requests. The third also checks the hostname,
passwords, secure cookies, PostgreSQL selection and live flags without making requests.
None of these checks proves a working call or inference.
System status deliberately keeps liveVoiceAvailable false: it is not a dynamic provider health check.
The console reports configured modes, not verified availability. Health UP means app/database health.

## API Contract

Fetch GET /api/v1/session, then send its csrfToken as X-CSRF-TOKEN on writes. Sign in with form-encoded
POST /api/login; fetch a fresh token afterward. Sign out with POST /api/logout.

| Method | Endpoint | Result |
| --- | --- | --- |
| GET | /api/v1/cases | Latest 100 cases with evidence |
| GET | /api/v1/cases/{id} | One case |
| GET | /api/v1/audit | Latest 100 audit entries |
| GET / POST | /api/v1/conversations | Own recent sessions / create session |
| GET | /api/v1/conversations/{id}/turns | Own history |
| POST | /api/v1/conversations/{id}/turns | {"text":"What is the latest case?"} |
| POST | /api/v1/voice/access-codes | Single-use 8-digit DTMF code |
| POST | /twilio/voice | Signed Twilio form webhook; access challenge |
| POST | /twilio/voice/access | Signed code exchange; ConversationRelay TwiML |
| WSS | /twilio/relay/{ticket} | Signed, single-use, call-bound handshake |

Turns return conversationId, text, mode, sources, caseId and confirmationRequired.
Only literal **confirm escalation** can commit a proposal. The model cannot bypass confirmation.
Cancellation, expiry, a changed case version or another question invalidates the proposal.
Escalation writes a local review-queue state; it sends no external email/SMS.

Open a phone conversation under Recent sessions to watch its persisted transcript refresh every
three seconds while Assistant is selected. This is a read-only transcript view, not a call-status
indicator or proof of a live connection. The console cannot append to or confirm a phone conversation;
telephone turns stay on the signed Twilio channel. Starting a new conversation or discussing a case
from the case list creates a separate console conversation. Existing console histories remain resumable.

New messages have a stable per-conversation sequence, even when timestamps match. Migration V2
preserves legacy messages in their previous timestamp/ID order before new sequenced messages; it
does not infer the original order of old messages whose timestamps were identical.

## Boundaries and Controls

- One workspace, two configured roles; not enterprise SSO or multi-tenancy.
- Cookie sessions, CSRF protection, password hashing, login/request limits and no credential endpoint.
- Twilio SDK signature validation and call-bound single-use tickets; caller ID is not authentication.
- Five-minute access codes, 90-second tickets, eight-minute phone sessions, 40 turns per conversation.
- Four concurrent calls; four cloud AI requests (12-second timeout) or one local Ollama request (30-second timeout). Busy requests fail rather than queue indefinitely.
- Evidence lookup, UTC calendar-year counts and confirmed escalation only. No payment/account changes.
- Confirmed means an analyst-recorded outcome. Flagged means open or escalated. Counts use observation dates.
- Conversation text expires after seven days (hourly cleanup). Audit records persist; no automatic audit deletion.
- No application audio recording. Questions reach the selected model server; local Ollama keeps intent inference on that host. Twilio still processes call audio/text when voice is enabled.
- Administrators can access the database; this is not a tamper-proof ledger.
- A slow voice turn gets one interruptible waiting notice after about two seconds, then its complete database-backed answer. The notice is transport-only and is not saved as case evidence or a transcript answer. Provider-token streaming and call reconnect recovery are not implemented.
- In-memory access tickets/rate counters require one API replica. Persistent case data lives in the database.

## Verification

```bash
bash scripts/build.sh
node frontend/scripts/ui-smoke.mjs
# Isolated UI fixtures for phone transcript polling, read-only controls and stale-response handling:
node frontend/scripts/transcript-smoke.mjs
# Run while idle, without simultaneous browser tests or case updates; restores to a separate database:
node scripts/database-smoke.mjs
# Optional: real local Ollama through a simulated voice protocol, with an isolated test database:
CASELINE_TEST_OLLAMA_VOICE=true ./mvnw -pl backend -Dtest=OllamaVoiceLiveTest test
```

Run browser checks against the running fictional app. Install Chromium with
`cd frontend && npx playwright install chromium`, or set PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH to an
existing Chrome executable. CASELINE_TEST_URL overrides the local URL. CASELINE_TEST_MUTATIONS=true
exercises confirmation only on a disposable fictional database with open CL-1006.
Screenshots go to ignored .local/. See [acceptance](docs/ACCEPTANCE.md) for live release gates.

The optional voice-protocol check uses fixture Twilio credentials, loopback HTTP/WebSocket traffic,
and the existing local Ollama model. It does not place a telephone call, convert speech, use a paid
API, expose a public endpoint or change the running app's PostgreSQL data. Keep the local model idle
during the check. It verifies protocol handling and database actions, not live Twilio connectivity.

## Structure

Backend packages separate entities, enums, repositories, services, controllers, DTOs and configuration.
Frontend contains the React/TypeScript console. Deploy and Compose provide server templates.
No private OEFMS dependency is required. Licensed under [Apache 2.0](LICENSE).
