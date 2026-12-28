# Verification Record

28 December 2026. These checks used fictional data and fixture provider responses.

| Check | Result |
| --- | --- |
| Java 21 Maven verification | 145 tests passed; no failures or skipped tests |
| TypeScript/Vite production build | Passed |
| Docker multi-stage build | Voice-workflow image passed with frontend build and the previous 111-test suite; not rebuilt for the CLI-only deployment increment |
| PostgreSQL 17 migration/seed | Passed; six cases and twelve evidence rows |
| PostgreSQL backup/restore | Passed into a separate temporary database; case/evidence/audit counts matched; original database retained |
| Caddy deployment configuration | Local config validation passed; no public certificate/domain check performed |
| Desktop browser, 1440 x 1000 | Login, evidence, assistant, exact count query, explicit escalation, audit and logout passed |
| Mobile browser, 390 x 844 | Login, evidence, assistant, count query, audit and logout passed; no page-level horizontal overflow |
| HTTP/WSS voice protocol | Signed local webhook, code exchange, socket setup, final prompt/reply and replay rejection passed with fixtures |
| Voice unit checks | Wrong call, partial prompt, interruption, setup timeout, expired/reused access codes and invalid signatures covered |
| Deployment preflight | 34 new service/context tests passed; checks hostname, cookies, passwords, database selection and live flags; no database connection or provider requests |
| Packaged CLI | Missing settings and mismatched hostname exited 1; valid offline fixture exited 0; flags without preflight exited 2 |
| Container CLI | Current JAR mounted read-only into the existing Java 21 image passed with networking disabled; 17 local checks passed, provider checks not run |
| Server Compose | Parsed configuration checked with fixtures: matching hostname forwarded, secure cookies enabled, PostgreSQL unpublished, API loopback-only |
| Live Twilio call | NOT RUN: no configured live credentials/public hostname |
| Real AI generation | NOT RUN: no configured live AI key/model |
| Public server TLS/WSS | NOT RUN: no server hostname/access supplied |

Browser screenshots are local in `.local/screenshots/`, excluded from Git. Browser automation used an
existing Playwright headless Chromium binary after the installed Chrome failed to launch. This did
not change the application's browser support or require any user browser profile access.

The local browser test escalated fictional case CL-1006 and left its audit history intact.
CL-1005 remains open for another rehearsal. No real transaction or external notification was sent.
Do not interpret these checks as live-service verification or production certification.
