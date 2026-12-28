# Verification Record

28 December 2026. These checks used fictional data and fixture provider responses.

| Check | Result |
| --- | --- |
| Java 21 Maven verification | 150 tests passed in the Docker build; no failures or skipped tests |
| TypeScript/Vite production build | Passed |
| Docker multi-stage build | Passed with the updated frontend, transcript migration, Luna adapter settings and all 150 Java tests |
| OpenAI Luna request contract | Fixture-backed test passed: explicit `reasoning.effort=none`, strict JSON schema, `store=false` and 600 output tokens; other OpenAI model IDs and Gemini do not receive the Luna-specific option |
| Local provider selection | OpenAI / `gpt-6-luna` configured privately; container restarted, health UP and UI HTTP 200; `LOCAL_REHEARSAL` with voice disabled |
| Local provider preflight | Account SID, provider and model formats accepted; exit 1 as expected for missing public URL, Twilio Auth Token/number and AI API key; no remote requests |
| PostgreSQL 17 migration/seed | Passed; six cases and twelve evidence rows |
| PostgreSQL backup/restore | Passed into a separate temporary database; case/evidence/audit counts matched; original database retained |
| PostgreSQL V1-to-V2 migration | Tested on a restored copy, then applied locally; all 20 existing transcript messages preserved, plus six cases, twelve evidence rows and ten pre-test audit entries |
| Caddy deployment configuration | Local config validation passed; no public certificate/domain check performed |
| Desktop browser, 1440 x 1000 | Login, evidence, assistant, exact count query, explicit escalation, audit and logout passed |
| Mobile browser, 390 x 844 | Login, evidence, assistant, count query, audit and logout passed; no page-level horizontal overflow |
| HTTP/WSS voice protocol | Signed local webhook, code exchange, socket setup, final prompt/reply and replay rejection passed with fixtures |
| Voice unit checks | Wrong call, partial prompt, interruption, setup timeout, expired/reused access codes and invalid signatures covered |
| Transcript API | Owner access, cross-channel write rejection, same-timestamp message ordering and legacy-row preservation passed |
| Phone transcript UI, 1440px and 390px | Fixture-backed auto-refresh, read-only controls, pause outside Assistant, stale-response cancellation, case-to-console transition, missing-history handling and logout passed; screenshots inspected |
| Deployment preflight | 34 new service/context tests passed; checks hostname, cookies, passwords, database selection and live flags; no database connection or provider requests |
| Packaged CLI | Missing settings and mismatched hostname exited 1; valid offline fixture exited 0; flags without preflight exited 2 |
| Container CLI | Current JAR mounted read-only into the existing Java 21 image passed with networking disabled; 17 local checks passed, provider checks not run |
| Server Compose | Parsed configuration checked with fixtures: matching hostname forwarded, secure cookies enabled, PostgreSQL unpublished, API loopback-only |
| Live Twilio call | NOT RUN: no configured live credentials/public hostname |
| Real AI generation | NOT RUN: model selected, but API key, model access and generation quota remain unverified |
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
