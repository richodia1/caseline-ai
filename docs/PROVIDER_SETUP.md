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
| `AI_PROVIDER` | `openai` or `gemini`; selects metadata checks and, when explicitly enabled, live intent inference. |
| `AI_MODEL` | A text model ID available to your provider account, without a URL or `models/` prefix. |
| `AI_API_KEY` | A project API key for the selected provider. Keep it secret. |

Provider choice, the actual model, number and public hostname remain operator decisions. No model is
silently selected, and no account credits, phone numbers or subscriptions are purchased by this code.

## Recommended Starting Configuration

As of 28 December 2026, start with OpenAI's `gpt-6-luna` for this bounded intent-routing workload:

```dotenv
AI_PROVIDER=openai
AI_MODEL=gpt-6-luna
AI_API_KEY=
CASELINE_AI_LIVE=false
CASELINE_VOICE_ENABLED=false
```

Fill the API key privately; leave the live switches off until account access and usage funding are
confirmed. The OpenAI adapter sends `reasoning.effort=none` for this exact model, while preserving
strict structured output, `store=false`, the 600-token response limit and the 12-second timeout.
Other model IDs retain their existing request parameters; check model compatibility before switching.
Gemini remains supported as an alternative.

This is a starting recommendation, not a measured quality or latency result. No real model request
has been verified yet. Twilio handles speech through ConversationRelay; the text model selects a
bounded intent, while CaseLine retrieves evidence, calculates counts and enforces confirmation.
No model training is required. Twilio promo credit does not fund OpenAI API usage.

OpenAI documents [Luna's structured output and reasoning support](https://developers.openai.com/api/docs/models/gpt-6-luna).
Its [deprecation schedule](https://developers.openai.com/api/docs/deprecations) lists GPT-4.1 mini's
shutdown for 14 January 2027, before this hackathon's deadline, so it is not the recommended setup.
Confirm access using your own account and evaluate real requests before enabling telephone traffic.

## Account Preparation

1. Sign in to the [Twilio Console](https://console.twilio.com/). Confirm the owning account and a
   voice-capable number. Review any trial restrictions and charges before provisioning anything.
2. Complete [ConversationRelay onboarding](https://www.twilio.com/docs/voice/conversationrelay/onboarding).
   An active account and a voice number do not by themselves prove ConversationRelay access.
3. Choose the AI provider and available text model. Create a dedicated project API key and set a usage
   budget. Follow the [OpenAI quickstart](https://developers.openai.com/api/docs/quickstart) or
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

Only after all local checks pass, this sends at most three HTTPS GET requests:

| Check | Endpoint and validation |
| --- | --- |
| `twilio_account_access` | Twilio Accounts API: account SID matches and status is active. |
| `twilio_voice_number` | Twilio IncomingPhoneNumbers API: the configured number belongs to the account and supports voice. |
| `ai_model_access` | OpenAI or Gemini model metadata API: configured model matches; Gemini also advertises `generateContent`. |

Requests use fixed official provider origins, a five-second connection timeout and a ten-second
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
- [ ] An AI provider, model, API credentials and usage budget are selected.
- [ ] The model metadata check passes with that account.
- [ ] Server hostname, DNS/TLS/WSS deployment approach and access are agreed.

Real two-way calls and AI generation still need provider-backed verification. Signature-validated
endpoints and interruption handling have fixture tests, which are not proof of a real call. The voice
access gate binds a short-lived console code to a role; caller ID is not authentication.

## References

- [Twilio Accounts API](https://www.twilio.com/docs/iam/api/account)
- [Twilio IncomingPhoneNumber API](https://www.twilio.com/docs/phone-numbers/api/incomingphonenumber-resource)
- [OpenAI model retrieval](https://developers.openai.com/api/reference/resources/models/methods/retrieve)
- [Gemini model metadata](https://ai.google.dev/api/models)
