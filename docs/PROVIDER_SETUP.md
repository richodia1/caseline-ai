# Twilio and AI Provider Setup

Provider preflight checks formats and optional metadata access. The voice endpoints are now implemented;
follow [deployment and first call](DEPLOYMENT.md) before pointing a number at a public server.

## Local Configuration

Create a local `.env` from `.env.example`, or provide the same values through process environment
variables. Keep `.env` out of Git, chat, screenshots and recordings. On macOS/Linux, restrict it to
your user with `chmod 600 .env`. Run Java commands from the repository root so the optional `.env`
import finds that file. Process environment variables take precedence over `.env` values.

Use one unquoted `KEY=value` per line. Do not include `export`, shell commands or inline comments.
The application reads the file as properties; it does not execute it as a shell script.

| Variable | Value to configure |
| --- | --- |
| `CASELINE_HTTP_PORT` | Optional local Docker port, default `8280`. |
| `CASELINE_PUBLIC_BASE_URL` | Your planned public HTTPS hostname origin, using port 443, with no credentials, path, query or fragment. |
| `TWILIO_ACCOUNT_SID` | Account SID for the account or subaccount that owns the telephone number. |
| `TWILIO_AUTH_TOKEN` | That account's Auth Token. Keep it secret; do not use test credentials or an API key SID here. |
| `TWILIO_PHONE_NUMBER` | An existing voice-capable Twilio number in E.164 format. |
| `AI_PROVIDER` | `ollama`, `openai` or `gemini`; selects metadata checks and, when explicitly enabled, live intent inference. |
| `AI_MODEL` | A text model ID available to your provider account, without a URL or `models/` prefix. |
| `AI_API_KEY` | A project API key for a cloud provider. Not needed or sent for Ollama. |
| `OLLAMA_BASE_URL` | Blank defaults to `http://127.0.0.1:11434` for Java and `http://host.docker.internal:11434` for Docker Desktop. |

Provider choice, the actual model, number and public hostname remain operator decisions. No model is
silently selected, and no account credits, phone numbers or subscriptions are purchased by this code.

## Local Ollama: No Paid Model API

Reuse an installed Ollama runtime and model store before downloading anything. CaseLine does not
install Ollama, pull a model or start its server automatically. The local test model is
[`qwen3:4b-instruct-2507-q4_K_M`](https://ollama.com/library/qwen3:4b-instruct-2507-q4_K_M).
It is a pretrained Qwen model running through Ollama; Ollama is the runtime, not a model named Llama.

```dotenv
AI_PROVIDER=ollama
AI_MODEL=qwen3:4b-instruct-2507-q4_K_M
AI_API_KEY=
OLLAMA_BASE_URL=
CASELINE_AI_LIVE=false
CASELINE_VOICE_ENABLED=false
```

Start your existing Ollama with cloud access disabled. If it is already running, retain the model
store it uses; do not start a second daemon on the same port. For a normal PATH installation:

```bash
OLLAMA_HOST=127.0.0.1:11434 OLLAMA_NO_CLOUD=1 OLLAMA_NUM_PARALLEL=1 OLLAMA_MAX_LOADED_MODELS=1 ollama serve
```

For a bundled installation, use the full executable path and set `OLLAMA_MODELS` to its existing
model directory. Verify `curl http://127.0.0.1:11434/api/tags` lists the exact configured model tag.
An API reachable at this address does not prove that generation works. With Java 21, explicitly
run the opt-in test, which invokes the actual adapter with five fictional questions:

```bash
CASELINE_TEST_OLLAMA=true ./mvnw --batch-mode --no-transfer-progress -pl backend -Dtest=OllamaIntentLiveTest test
```

`CASELINE_TEST_OLLAMA_MODEL` can select another already-installed local model for that test. It always
uses loopback, not a cloud API, and makes no database changes. Normal builds skip the live-model test.
The fixture is a small workflow check, not a general model-quality or production-readiness benchmark.
After it passes, enable `CASELINE_AI_LIVE=true`, rebuild the API, and ask the same questions in the
console. `LIVE_AI` means real model inference, including Ollama; it does not enable telephone calls.

Requests use Ollama's [schema-constrained chat API](https://docs.ollama.com/api/chat), temperature 0,
2,048 context tokens, at most 160 generated tokens, and a 30-second timeout. Only one local inference
request runs at a time. The model is kept loaded for ten minutes after a request; cold starts may be
slower. Check latency on your actual hardware before a phone demo. Errors never trigger paid cloud
fallback or silently return rehearsal answers. Only locally installed models are supported; disable
cloud features in the daemon with `OLLAMA_NO_CLOUD=1` as described in the [Ollama FAQ](https://docs.ollama.com/faq).

Allowed origins are exactly `http://127.0.0.1:11434`, `http://localhost:11434`,
`http://host.docker.internal:11434` and `http://ollama:11434`. Do not expose port 11434 through a
public tunnel or reverse proxy. Docker Desktop on the Mac reaches the native runtime through
`host.docker.internal`. On a Linux server, provision a separate private `ollama` service on the same
Docker network, with its own model volume and no published port, and select `http://ollama:11434`.
That server service is not provisioned by the supplied Compose file; Mac setup is not a server deployment.

There is no paid AI API token usage in this local path. Hardware/electricity, hosting and Twilio
Voice/ConversationRelay costs remain separate. No model training is required.

### Local Voice-Protocol Check

While waiting for Twilio account access, test the whole message path against the installed model:

```bash
CASELINE_TEST_OLLAMA_VOICE=true ./mvnw --batch-mode --no-transfer-progress -pl backend -Dtest=OllamaVoiceLiveTest test
```

This starts a separate loopback-only API on a random port with a disposable in-memory database.
It ignores the private `.env`, uses fixture Twilio credentials, and sends signed webhook/relay
messages directly to that local server. Only Ollama performs actual inference; no Twilio service
is contacted. `CASELINE_TEST_OLLAMA_MODEL` selects another already-installed local model if needed.
The test is skipped unless explicitly enabled, and is bounded to three minutes.

The scenario checks case/evidence retrieval, an exact database count, an escalation proposal that
does not yet modify the case, explicit confirmation, repeated-confirmation protection, audit and
transcript persistence, viewer write denial, and rejection of reused relay tickets. A console turn
cannot confirm the simulated phone session's proposal. The running app's database and voice flag
are untouched. Keep other local model requests idle during the test.

The relay client accepts one non-final waiting notice for slow turns and then waits for the final
answer. Each turn reports both answer time and waiting-notice time. The notice is generated by the
application, not the model, and does not add transcript or audit rows. It follows the
[ConversationRelay text-message protocol](https://www.twilio.com/docs/voice/conversationrelay/websocket-messages)
with `last=false` and `interruptible=true`; the complete answer ends the turn with `last=true`.

Passing this check is **not** proof of public TLS/WSS, telephone audio, speech recognition/synthesis,
Twilio account access, real-call latency or a working external phone call. Those remain the next gate.

## Optional Cloud Providers

OpenAI and Gemini remain supported if you later choose a paid/cloud model. Select an available,
structured-output-capable model and provide its API key privately. OpenAI requests use strict JSON,
`store=false`, a 600-token output limit and a 12-second timeout; `gpt-6-luna` also receives
`reasoning.effort=none`. Other OpenAI model IDs keep their existing request parameters.

OpenAI documents [Luna's structured output and reasoning support](https://developers.openai.com/api/docs/models/gpt-6-luna).
Its [deprecation schedule](https://developers.openai.com/api/docs/deprecations) lists GPT-4.1 mini's
shutdown for 14 January 2027, before this hackathon's deadline, so it is not the recommended setup.
Confirm access using your own account and evaluate real requests before enabling telephone traffic.

## Account Preparation

1. Sign in to the [Twilio Console](https://console.twilio.com/). Confirm the owning account and a
   voice-capable number. Review any trial restrictions and charges before provisioning anything.
2. Complete [ConversationRelay onboarding](https://www.twilio.com/docs/voice/conversationrelay/onboarding).
   An active account and a voice number do not by themselves prove ConversationRelay access.
3. Choose a locally installed Ollama model, or a cloud provider and available text model. For cloud
   providers, create a dedicated project API key and set a usage budget. Follow the [OpenAI quickstart](https://developers.openai.com/api/docs/quickstart) or
   [Gemini API documentation](https://ai.google.dev/gemini-api/docs). OpenAI API usage is separate from
   a ChatGPT subscription; verify the API project's available credits and billing settings.
4. Choose a hostname for your server and plan DNS, a valid TLS certificate and WebSocket forwarding.
   Follow the deployment guide for the voice routes. Do not expose the database or development ports publicly.

## Offline Preflight

Build with Java 21, then run:

```bash
./mvnw --batch-mode --no-transfer-progress clean verify
java -jar backend/target/caseline-api.jar --preflight
```

This validates formats only. It does not resolve DNS, send credentials, call Twilio, invoke a model,
or open a listening HTTP port. Missing/invalid settings appear as `FAILED`; remote checks remain
`NOT_RUN`. Exit code 0 means configuration syntax passed, not that service access is verified.

For the public live-demo configuration, add `--deployment` to also check the matching hostname,
secure cookies, deployment passwords, PostgreSQL settings and enabled AI/voice switches. See
[server preflight](DEPLOYMENT.md). It is intentionally stricter than local rehearsal. When combined
with `--check-providers`, **all** deployment and provider-format checks must pass before any request.

## Explicit Read-Only Provider Checks

```bash
java -jar backend/target/caseline-api.jar --preflight --check-providers
```

Only after all local checks pass, this sends at most three GET requests:

| Check | Endpoint and validation |
| --- | --- |
| `twilio_account_access` | Twilio Accounts API: account SID matches and status is active. |
| `twilio_voice_number` | Twilio IncomingPhoneNumbers API: the configured number belongs to the account and supports voice. |
| `ai_model_access` | OpenAI/Gemini model metadata, or local Ollama `/api/tags`: configured model matches; Ollama must report an installed, non-cloud model with positive size. |

Requests use fixed official HTTPS provider origins or the allowlisted local Ollama origin, a five-second connection timeout and a ten-second
request timeout. Redirects are not followed. Gemini credentials are sent in a header, not in the URL.
Provider responses, secrets, phone numbers and exception messages are not included in the report.
The report deliberately leaves `liveVoiceAvailable` false.

These checks do not create or modify resources, buy numbers, place calls, send messages, generate
tokens, or change webhooks. They cannot establish model quality, available generation quota,
streaming/tool support, call quality, or ConversationRelay access. A model metadata request succeeding
does not prove that a generation request will succeed. Real credentials have to be checked separately
from the mocked provider responses used by automated tests.

Exit code 0 means the requested checks passed. Exit code 1 means configuration or provider checks
failed. `--check-providers` or `--deployment` without `--preflight` returns exit code 2 rather than starting a server.

## Completion Gate

Step 2 is not complete until the operator has confirmed:

- [ ] The owning Twilio account and voice number pass the remote checks.
- [ ] ConversationRelay onboarding/access is confirmed in the Console.
- [ ] An AI provider and model are selected; credentials and budget are needed for cloud providers only.
- [ ] The model metadata check and actual inference pass on the deployment host.
- [ ] Server hostname, DNS/TLS/WSS deployment approach and access are agreed.

Real two-way calls and deployment-host AI generation need provider-backed verification. Signature-validated
endpoints and interruption handling have fixture tests, which are not proof of a real call. The voice
access gate binds a short-lived console code to a role; caller ID is not authentication.

## References

- [Twilio Accounts API](https://www.twilio.com/docs/iam/api/account)
- [Twilio IncomingPhoneNumber API](https://www.twilio.com/docs/phone-numbers/api/incomingphonenumber-resource)
- [OpenAI model retrieval](https://developers.openai.com/api/reference/resources/models/methods/retrieve)
- [Gemini model metadata](https://ai.google.dev/api/models)
