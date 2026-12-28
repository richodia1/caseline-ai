# Deployment and First Real Call

Use fictional records only. This is a single-instance hackathon demo, not a production banking system.
Real calls and model requests can incur provider charges.

## Server

1. Prepare Docker/Compose and a hostname pointing to the server. Allow TCP 80/443. Keep PostgreSQL and
   port 8280 off the public network.
2. Clone the repository and create `.env` from `.env.example`. Restrict it with `chmod 600 .env`.
   Do not put secrets in Git, screenshots or chat.
3. Set `CASELINE_DOMAIN` to the hostname and `CASELINE_PUBLIC_BASE_URL` to its exact HTTPS origin.
   Set distinct generated operator/viewer passwords of 16+ characters and a unique database password.
4. Set `SESSION_COOKIE_SECURE=true`. Keep `CASELINE_DEMO=true` for fictional hackathon data.
5. Configure `AI_PROVIDER`, a structured-output-capable `AI_MODEL` and `AI_API_KEY`.
   Enable `CASELINE_AI_LIVE=true` when ready to make real requests.
6. Configure the Twilio account SID, Auth Token and voice number. Confirm ConversationRelay access
   and onboarding in that account before enabling `CASELINE_VOICE_ENABLED=true`.

```bash
docker compose -f compose.yml -f compose.server.yml up --build -d
docker compose -f compose.yml -f compose.server.yml ps
```

Caddy obtains a TLS certificate and proxies HTTP/WebSocket traffic. Do not rewrite Twilio paths or
append query parameters: signatures are checked against the exact configured external URL, including
the WSS scheme on relay handshakes. Access logging is not enabled; never log connection-ticket paths.
If another proxy owns ports 80/443, configure its equivalent HTTPS/WSS routes instead.

Check `/actuator/health`, then sign in over HTTPS. Health UP is not proof of AI or Twilio access.
Ask a question and verify a real AI-mode reply, not an unavailable message. An incompatible model
fails closed instead of silently reverting to rehearsal.

## Twilio and First Call

Set the number's incoming voice webhook to POST `https://YOUR_HOSTNAME/twilio/voice`.
Use the account owning the number, not Twilio test credentials. Follow the official
[ConversationRelay onboarding](https://www.twilio.com/docs/voice/conversationrelay/onboarding).
The integration implements Twilio's [message protocol](https://www.twilio.com/docs/voice/conversationrelay/websocket-messages)
and Java SDK [signature validation](https://www.twilio.com/docs/usage/security).

1. Open Assistant in the authenticated console and generate an access code.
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
