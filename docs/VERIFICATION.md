# Verification Record

28 December 2026. Checks use fictional data. Provider protocol tests use fixtures except for the
explicit local Ollama inference checks below; no real Twilio call has been verified.

| Check | Result |
| --- | --- |
| Java 21 Maven verification | Latest native `clean verify`: 189 tests discovered, 187 passed, no failures/errors, two opt-in local-model tests skipped by default. Both optional checks have passed separately against Ollama; the voice-protocol check was rerun for this increment |
| TypeScript/Vite production build | Passed |
| Docker multi-stage build | Latest image built successfully with the cached unchanged frontend; Java verification discovered 189 tests, 187 passed and two opt-in local-model tests skipped. API restarted with the new voice-handler code; existing PostgreSQL volume retained |
| OpenAI Luna request contract | Fixture-backed test passed: explicit `reasoning.effort=none`, strict JSON schema, `store=false` and 600 output tokens; other OpenAI model IDs and Gemini do not receive the Luna-specific option |
| Local provider selection | Ollama / `qwen3:4b-instruct-2507-q4_K_M`; existing Mac runtime and model store reused, no model download and no paid API requests |
| Ollama request contract | Fixture tests cover local origins, no API-key headers, schema validation, response limits, incomplete responses and no cloud fallback; metadata checks reject absent/cloud model fixtures |
| Local provider preflight | Account SID and Ollama settings accepted without an API key. Exit 1 as expected for missing public URL, Twilio Auth Token and voice number; no provider requests |
| PostgreSQL 17 migration/seed | Passed; six cases and twelve evidence rows |
| PostgreSQL backup/restore | Passed into a separate temporary database; case/evidence/audit counts matched; original database retained |
| PostgreSQL V1-to-V2 migration | Tested on a restored copy, then applied locally; all 20 existing transcript messages preserved, plus six cases, twelve evidence rows and ten pre-test audit entries |
| Caddy deployment configuration | Local config validation passed; no public certificate/domain check performed |
| Desktop browser, 1440 x 1000 | Login, evidence, assistant, exact count query, explicit escalation, audit and logout passed |
| Mobile browser, 390 x 844 | Login, evidence, assistant, count query, audit and logout passed; no page-level horizontal overflow |
| HTTP/WSS voice protocol | Signed local webhook, code exchange, socket setup, final prompt/reply and replay rejection passed with fixtures |
| Local voice protocol with real Ollama | Opt-in `OllamaVoiceLiveTest` passed nine turns in isolated H2: operator case/evidence/count/propose/confirm/repeat/refusal plus viewer proposal/confirmation denial. Source IDs and count matched records; one confirmation audit event, version increment and 14 ordered operator transcript entries verified; console confirmation and reused relay ticket rejected |
| Voice unit checks | Wrong call, partial prompt, one waiting notice per slow turn, no notice after fast replies, interruption/new-turn/disconnect suppression, send failure, setup/maximum-call expiry and immediate connection-slot release covered. Separate access/signature tests cover expired/reused codes and invalid signatures |
| Transcript API | Owner access, cross-channel write rejection, same-timestamp message ordering and legacy-row preservation passed |
| Phone transcript UI, 1440px and 390px | Fixture-backed auto-refresh, read-only controls, pause outside Assistant, stale-response cancellation, case-to-console transition, missing-history handling and logout passed; screenshots inspected |
| Deployment preflight | 34 new service/context tests passed; checks hostname, cookies, passwords, database selection and live flags; no database connection or provider requests |
| Packaged CLI | Missing settings and mismatched hostname exited 1; valid offline fixture exited 0; flags without preflight exited 2 |
| Container CLI | Current JAR mounted read-only into the existing Java 21 image passed with networking disabled; 17 local checks passed, provider checks not run |
| Server Compose | Parsed configuration checked with fixtures: matching hostname forwarded, secure cookies enabled, PostgreSQL unpublished, API loopback-only |
| Live Twilio call | NOT RUN: no configured live credentials/public hostname |
| Real AI generation | Five fictional intent checks passed through the actual adapter and native Ollama 0.40.19: latest, follow-up evidence, ATM/year counts, escalation proposal and unsupported requests. Final run took 4.24-5.85 seconds per request on this Mac; not a general quality/latency benchmark |
| Running Docker app with local AI | Health UP; `LIVE_AI`, voice disabled. Authenticated API checks passed for latest/evidence source IDs, database-matched ATM count, escalation proposal/cancellation, unsupported request and logout. All case statuses/versions unchanged. First inference took 13.39s; subsequent inference requests took 2.52-4.12s |
| Post-rebuild smoke check | Health UP, frontend HTTP 200, operator login, six existing cases, `LIVE_AI`, voice disabled and logout passed. No case changes or provider calls in this restart check |
| Local-AI browser regression | Desktop 1440px and mobile 390px passed login, evidence, real AI latest/count questions, audit and logout, with no horizontal overflow; screenshots inspected |
| Public HTTPS/WSS | NOT RUN: neither a local tunnel nor hosted endpoint has been configured |

Browser screenshots are local in `.local/screenshots/`, excluded from Git. Browser automation used an
existing Playwright headless Chromium binary after the installed Chrome failed to launch. This did
not change the application's browser support or require any user browser profile access.

Phone-transcript screenshots use intercepted API fixtures and are not evidence of a real telephone
call. The PostgreSQL upgrade was preceded by an ignored local backup under `.local/backups/`.
The count-based restore smoke test initially overlapped with browser-generated audit writes and
reported a mismatch; it passed when rerun without concurrent activity. Run that test while idle;
it does not establish snapshot consistency across separate live reads during concurrent writes.

The local browser test escalated fictional case CL-1006 and left its audit history intact.
CL-1005 remains open for another rehearsal. No real transaction or external notification was sent.
Do not interpret these checks as live-service verification or production certification.

The voice-protocol scenario uses fixture Twilio credentials and loopback HTTP/WebSocket messages;
it is not a Twilio call and does not test audio, speech recognition/synthesis or public TLS/WSS.
In the latest run, its first model turn took 16.06 seconds and subsequent model turns took 2.60-4.19
seconds. Each of the six model turns received exactly one non-final waiting notice after 2.00-2.44
seconds, followed by its final answer. Three literal confirmation turns took under 0.02 seconds and
received no waiting notice because confirmation is enforced by application code, not delegated to
the model. The 14 operator transcript entries and single confirmation audit event were unchanged by
these transport-only notices. This improves initial feedback, not inference speed; real spoken pacing
remains unverified. The test ignores `.env` and does not change the running PostgreSQL data.
Live Twilio calling remains disabled while the operator waits for the promo code.

The first Ollama evaluation misrouted an evidence follow-up and later returned an invalid case ID
for an unsupported request. The prompt and local output schema were tightened, and the five checks
then passed. Unknown model/hardware combinations still require evaluation. The opt-in five-question test
does not prove a real voice call, multi-user capacity or arbitrary question accuracy.
