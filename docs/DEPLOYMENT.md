# Public Access and First Real Call

Use fictional records only. This is a single-instance hackathon demo, not a production banking system.
Real calls and cloud model requests can incur provider charges. Local Ollama uses your own hardware
without paid model API tokens; Twilio and hosting costs still apply.

A dedicated server is optional. The hackathon requires a working agent and judge testing access,
not a particular hosting provider. See the [official rules](https://twilio.devpost.com/rules).
Finish local checks first; choose a tunnel for development or persistent hosting for availability.

## Local Voice Testing

Twilio documents [ngrok for local ConversationRelay development](https://www.twilio.com/en-us/blog/voice-ai-build-voice-bots-conversation-relay).
No tunnel is started automatically by this project.

1. Before exposing the app, configure distinct generated operator/viewer/database passwords in
   `.env`, set `SESSION_COOKIE_SECURE=true`, and keep AI/voice disabled until provider setup is ready.
   Keep `CASELINE_DEMO=true`; use fictional data only. Follow the database password rotation note
   below if the existing PostgreSQL volume was initialized with a different password.
2. Run the local Compose app. Install and authenticate ngrok using its official setup instructions,
   then run `ngrok http http://127.0.0.1:8280`.
3. Set `CASELINE_PUBLIC_BASE_URL` to the assigned HTTPS origin and `CASELINE_DOMAIN` to its bare
   hostname. Configure provider values privately; confirm account access and spending limits before
   enabling `CASELINE_AI_LIVE` and `CASELINE_VOICE_ENABLED`.
4. Use `docker compose run --rm --no-deps -T api --preflight --deployment`, then opt into provider
   metadata checks as described in [provider setup](PROVIDER_SETUP.md).
5. Apply settings with `docker compose up --no-build -d api`. Sign in using the **HTTPS tunnel URL**,
   not the localhost URL, because cookies are now secure. Configure the Twilio webhook and follow
   the first-call checklist below. If the tunnel hostname changes, update both the app and webhook.

This route uses `compose.yml` only, not the Caddy/server override. The Mac, app, tunnel and network
must stay running for calls to reach the agent. Local testing is not a promise of judging-period
availability; choose a reliable access arrangement before submission.

## Server

1. Prepare Docker/Compose and a hostname pointing to the server. Allow TCP 80/443. Keep PostgreSQL and
   port 8280 off the public network.
2. Clone the repository and create `.env` from `.env.example`. Restrict it with `chmod 600 .env`.
   Do not put secrets in Git, screenshots or chat.
3. Set `CASELINE_DOMAIN` to the hostname and `CASELINE_PUBLIC_BASE_URL` to its exact HTTPS origin.
   Set distinct generated operator/viewer/database passwords of 16+ characters. Operator/viewer
   passwords must fit within 72 UTF-8 bytes. Random hex values avoid Compose/property-file escaping.
4. Set `SESSION_COOKIE_SECURE=true`. Keep `CASELINE_DEMO=true` for fictional hackathon data.
5. Configure `AI_PROVIDER` and a structured-output-capable `AI_MODEL`. Set `AI_API_KEY` for cloud
   providers only. For Ollama, provision a private runtime/model store on the deployment host and
   configure `OLLAMA_BASE_URL` as described in [provider setup](PROVIDER_SETUP.md#local-ollama-no-paid-model-api).
   The Ollama process on your Mac is not automatically accessible to a remote server.
   Enable `CASELINE_AI_LIVE=true` when ready to make real requests.
6. Configure the Twilio account SID, Auth Token and voice number. Confirm ConversationRelay access
   and onboarding in that account before enabling `CASELINE_VOICE_ENABLED=true`.

```bash
docker compose -f compose.yml -f compose.server.yml build api
docker compose -f compose.yml -f compose.server.yml run --rm --no-deps -T api --preflight --deployment
```

Stop and fix any `FAILED` checks before starting the server. This offline command checks provider
formats, hostname/origin agreement, secure cookies, distinct non-default passwords, PostgreSQL
selection, and enabled AI/voice switches. It starts neither the API nor the database, opens no HTTP
port, and makes no provider requests. Reports contain setting names and results, not values.
The disposable container is removed on exit; see the [Compose run reference](https://docs.docker.com/reference/cli/docker/compose/run/).
The check does not resolve DNS, obtain TLS, authenticate to PostgreSQL or prove a working call.

Once the offline check passes, explicitly request the read-only provider metadata checks:

```bash
docker compose -f compose.yml -f compose.server.yml run --rm --no-deps -T api --preflight --deployment --check-providers
```

Only after the requested checks pass and account access/budget have been confirmed:

```bash
docker compose -f compose.yml -f compose.server.yml up --no-build -d
docker compose -f compose.yml -f compose.server.yml ps
```

Caddy obtains a TLS certificate and proxies HTTP/WebSocket traffic. Do not rewrite Twilio paths or
append query parameters: signatures are checked against the exact configured external URL, including
the WSS scheme on relay handshakes. Access logging is not enabled; never log connection-ticket paths.
If another proxy owns ports 80/443, configure its equivalent HTTPS/WSS routes instead.

Check `/actuator/health`, then sign in over HTTPS. Health UP is not proof of AI or Twilio access.
Ask a question and verify a real AI-mode reply, not an unavailable message. An incompatible model
fails closed instead of silently reverting to rehearsal.

The same offline check is available with Java 21, without Docker:

```bash
java -jar backend/target/caseline-api.jar --preflight --deployment
```

For this form set `DATABASE_URL` and `DATABASE_USER` in the environment or `.env`; Compose normally
supplies them. It still does not connect to that database. `--deployment` requires `--preflight`,
otherwise the process exits with code 2 without starting a server. Code 1 means failed checks;
code 0 means only that the requested checks passed, not that the service is live.

## Twilio and First Call

Set the number's incoming voice webhook to POST `https://YOUR_HOSTNAME/twilio/voice`.
Use the account owning the number, not Twilio test credentials. Follow the official
[ConversationRelay onboarding](https://www.twilio.com/docs/voice/conversationrelay/onboarding).
The integration implements Twilio's [message protocol](https://www.twilio.com/docs/voice/conversationrelay/websocket-messages)
and Java SDK [signature validation](https://www.twilio.com/docs/usage/security).

1. Open Assistant in the authenticated console and generate an access code.
   With Ollama, first ask a case question in a separate console conversation to load the model and
   check its response time. The tested Intel Mac's first protocol turn took about 18 seconds;
   subsequent model turns took roughly 3-6 seconds. This is not a measured real-call latency and
   is not a guarantee on other hardware. Keep Ollama running and evaluate spoken pacing before recording.
   A slow turn sends one interruptible waiting notice on the first scheduler tick after two seconds
   (normally within another half second), followed by the full answer when ready. This is not provider
   token streaming and does not reduce inference time. Verify the notice and interruption on a real call.
2. Call the displayed Twilio number; enter eight digits on the telephone keypad.
3. Ask for the latest case and why it was flagged; compare spoken source IDs to recorded evidence.
4. Ask for confirmed ATM fraud cases in the year shown in the records; verify the exact database count.
5. Request escalation. Confirm only after hearing the case ID and destination.
6. Inspect Review queue and Audit trail. No external email/SMS notification should be claimed.
7. Repeat as viewer: a write must be denied. Test interruption, silence, expiry, disconnect and repeat confirmation.

A code binds the call to the signed-in role; caller ID is not an access grant. A disconnect after
confirmation does not undo a committed action. Check the audit before retrying. A new call requires
a fresh code; reconnect persistence is not implemented. Calls end after eight minutes.

## Backup

Keep an independent PostgreSQL backup with restricted access, not in the public repository:

```bash
umask 077
mkdir -p .local/backups
docker compose exec -T database pg_dump -U caseline -d caseline -Fc > .local/backups/caseline.dump
```

Verify restoration into a **separate empty database**, never the live database. Changing
DATABASE_PASSWORD after volume initialization does not change the stored PostgreSQL role password;
rotate both deliberately. Do not use `docker compose down -v` as a restart command.

## Remaining Verification

The public server, real inference, real inbound number, trusted WSS and backup/restore drill still
require verification. Do not call the voice integration verified until an external telephone completes
the scenario. Keep the deployed service available through judging. Enterprise SSO, tenant isolation,
external notification delivery and OEFMS integration are outside this increment.
