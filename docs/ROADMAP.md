# CaseLine AI Implementation Roadmap

Created 8 December 2026. This is a development plan, not a claim that voice features already work.

## Incremental Delivery

Updated 28 December 2026. Each "next" moves one focused increment forward on a feature branch,
with tests and a pull request. Percentages are planning estimates for the hackathon MVP, not
production-readiness scores. A pending credential or real-call check must not be marked complete.

| Step | Milestone | Target | Status |
| --- | --- | --- | --- |
| 1 | Java API foundation and repeatable tests | 10% | Implemented; foundation PR merged. |
| 2 | Provider setup, secrets and connection checks | 20% | Preflight and local Ollama adapter implemented; existing Qwen 4B instruction model passed five real intent checks on the Mac. Twilio credentials, ConversationRelay access and public hostname remain unverified. |
| 3 | First real two-way telephone conversation | 35% | HTTP/WSS routes, access codes and AI adapters implemented. A loopback voice-protocol scenario now passes with real Ollama inference, confirmation, audit/transcripts and viewer denial in an isolated database. Actual Twilio audio/call remains unverified; promo credit is pending. |
| 4 | Case database, authentication and role-protected access | 45% | PostgreSQL migration and six fictional cases; session/CSRF and operator/viewer checks tested. Single workspace only. |
| 5 | Evidence-grounded case lookup and explanation tools | 55% | Recorded evidence and source IDs implemented; no model-generated evidence or fraud verdicts. |
| 6 | Exact channel/date/outcome management questions | 65% | UTC calendar-year counts implemented; arbitrary date ranges deferred. |
| 7 | Confirmed escalation and audit history | 75% | Confirmation, expiry, version checks and duplicate protection implemented. Free-form notes deferred outside this focused MVP. |
| 8 | React operator console | 85% | Cases, assistant, review queue and audit; phone transcripts auto-refresh and are read-only in the console. |
| 9 | Public access, security and end-to-end reliability | 95% | Local Docker/PostgreSQL running; tunnel guidance, HTTPS/WSS template and offline deployment preflight provided. Slow-turn waiting notices, interruption/disconnect suppression and connection cleanup tested locally. Public access remains unverified. |
| 10 | Judge access, public demo video and submission package | 100% | Rehearsal and acceptance checklist prepared. Live demo access, video and submission remain outstanding. |

Current estimate: approximately 70%. Later local-code steps were implemented while provider setup
remains pending; table percentages are milestone targets, not a claim of linear completion.
See [provider setup](PROVIDER_SETUP.md) for commands and the outstanding completion gate.
The first complete demonstration should be a call that retrieves a fictional case, explains its
recorded evidence, and confirms an escalation visible in the operator console.

## Foundation

- Java 21 API with separate controllers, DTOs, enums and services.
- Repeatable Maven build with unit and HTTP tests.
- Minimal health probes without environment/configuration disclosure.
- Container configuration, setup instructions and clear private-project boundaries.

Completion requires a passing `./mvnw clean verify` and live HTTP smoke checks.
This milestone alone is not an eligible working voice-agent submission.

## Accounts and First Call

- Confirm a Twilio account, voice-capable number and ConversationRelay access.
- Select an installed local LLM or a cloud provider and budget; keep credentials in local/server secret storage only.
- Implement signature-validated Twilio webhooks and the secure WebSocket conversation endpoint.
- Return bounded spoken responses, handle interruptions and fail clearly on timeouts.
  Slow turns receive one interruptible waiting notice after about two seconds, followed by the complete
  database-backed response. Provider-token streaming is deferred.
- Disclose that the caller is speaking with an AI assistant.

Acceptance: a real telephone call holds a two-way conversation with the deployed service.
An ordinary trial account may not include ConversationRelay; verify account eligibility before
buying services. Request hackathon credits through the official event page if eligible.

## Case Data and Read Tools

- PostgreSQL migrations and a small, clearly fictional case fixture set.
- Entities, repositories and application services for case retrieval.
- Authentication and role checks before exposing case data; caller ID is not authentication.
- Narrow tools for case details, recorded flag reasons and channel/date/outcome counts.
- Explicit time-zone/date boundaries, including the distinction between flagged and confirmed fraud.

Acceptance: voice answers match the underlying records; missing information is acknowledged.
No model-generated SQL or unrestricted database access.

## Confirmed Actions and Console

- Confirm-before-write escalation, with idempotency and audit records. Notes are deferred.
- A React/TypeScript console for cases, conversation summaries and action history.
- Minimum necessary data passed to the model, with a documented retention policy.
- No payment release, account blocking or automatic fraud adjudication.

Acceptance: an authorised caller can confirm an escalation and see exactly one persisted action.
Interrupted, repeated and unauthorised requests cannot silently change cases.

## Deployment and Reliability

- Public HTTPS/WSS through a development tunnel or hosted deployment, with secrets outside the repository.
- Bounded call duration, usage limits, rate limits and safe error messages.
- Tests for silence, interruptions, ambiguous requests, unknown cases and provider failures.
- End-to-end checks from a phone outside the development machine's network.
- Independent fictional demo mode; optional private-system adapters must not be required to run it.

Acceptance: the published setup steps reproduce the app and a real call completes the scenario.

## Submission

- Public repository with an open-source licence and complete setup/testing instructions.
- Working telephone number or hosted outbound-call trigger for judges.
- Public YouTube video under three minutes, showing a real call near the start.
- Description and architecture reflecting only implemented, verified behaviour.
- Clearly identify any pre-existing components reused, if that changes during development.
- Keep the deployed demo available through the judging period, not just until submission.

Current event deadline: 25 January 2027, 17:00 Pacific / 26 January 2027, 01:00 UK.
Re-check official rules before submitting; this repository is not a substitute for those rules.

## References

- Event and requirements: https://twilio.devpost.com/
- Official rules: https://twilio.devpost.com/rules
- ConversationRelay: https://www.twilio.com/docs/voice/conversationrelay
- Spring Boot requirements: https://docs.spring.io/spring-boot/system-requirements.html
- Maven Wrapper: https://maven.apache.org/tools/wrapper/
