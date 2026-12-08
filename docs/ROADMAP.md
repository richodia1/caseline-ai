# CaseLine AI Implementation Roadmap

Created 8 December 2026. This is a development plan, not a claim that voice features already work.

## Foundation

- Java 21 API with separate controllers, DTOs, enums and services.
- Repeatable Maven build with unit and HTTP tests.
- Minimal health probes without environment/configuration disclosure.
- Container configuration, setup instructions and clear private-project boundaries.

Completion requires a passing `./mvnw clean verify` and live HTTP smoke checks.
This milestone alone is not an eligible working voice-agent submission.

## Accounts and First Call

- Confirm a Twilio account, voice-capable number and ConversationRelay access.
- Select an LLM provider and budget; keep credentials in local/server secret storage only.
- Implement signature-validated Twilio webhooks and the secure WebSocket conversation endpoint.
- Stream model responses, handle interruptions and recover from timeouts.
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

- Confirm-before-write tools for notes and escalation, with idempotency and audit records.
- A React/TypeScript console for cases, conversation summaries and action history.
- Minimum necessary data passed to the model, with a documented retention policy.
- No payment release, account blocking or automatic fraud adjudication.

Acceptance: an authorised caller can confirm an escalation and see exactly one persisted action.
Interrupted, repeated and unauthorised requests cannot silently change cases.

## Deployment and Reliability

- Server deployment behind HTTPS/WSS, with secrets outside the repository.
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
