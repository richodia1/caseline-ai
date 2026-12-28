# Acceptance Checklist

Updated 28 December 2026. Configuration, automated fixtures and real calls are different proof levels.

## Local Checks

- Build the frontend and run Maven verification with Java 21.
- Start with PostgreSQL; verify migrations, six cases, login, evidence and audit.
- Run `frontend/scripts/ui-smoke.mjs` on desktop/mobile and inspect screenshots.
- Check a proposal alone does not change a case; confirmation changes it exactly once.
- Check viewer denial, conversation ownership and CSRF protection.
- Check invalid AI responses fail closed, without a falsely labelled fallback.
- Check signature validation, expired/reused codes, wrong-call rejection and bounded voice sessions.
- Check simulated final voice prompts produce text replies and interruption suppresses stale output.
- Check slow turns receive only one non-final waiting notice; fast turns receive none. Interruptions,
  disconnects and send failures must suppress later output; closed calls must release their connection slot.
- Run the opt-in local voice-protocol check with real Ollama, isolated data and fixture Twilio credentials:
  `CASELINE_TEST_OLLAMA_VOICE=true ./mvnw -pl backend -Dtest=OllamaVoiceLiveTest test`.
- Check phone transcripts refresh, remain read-only in the console, and stop updating after switching sessions or signing out.
- Check console requests cannot confirm a telephone proposal and new transcript messages retain turn order.

## Before Submission

- [ ] Configure real Twilio credentials privately and verify ConversationRelay access/spending limits; Ollama requires no AI API key.
- [ ] Pass `--preflight --deployment`, then explicitly run the read-only provider checks.
- [ ] Verify trusted public HTTPS/WSS using a local tunnel or hosted app; arrange reliable access through judging.
- [ ] Complete a real telephone conversation with the configured AI provider.
- [ ] Verify spoken evidence, counts, confirmation, waiting-message pacing, interruption, disconnect recovery procedure and viewer denial.
- [ ] Restore a database backup into an isolated database.
- [ ] Confirm the public repository includes the tested commit, licence and setup instructions.
- [ ] Record a public YouTube video under three minutes, showing a real call near the start.
- [ ] Give judges the public console URL, phone number and dedicated credentials in the appropriate private form.
- [ ] Re-check the event rules, submit, and keep the service available through judging.

## Three-Minute Demo

| Time | Proof |
| --- | --- |
| 0:00-0:15 | Real connected call: ask for the latest case. |
| 0:15-0:45 | Spoken summary alongside the matching case and evidence IDs. |
| 0:45-1:15 | Why it was flagged; distinguish evidence from a confirmed fraud outcome. |
| 1:15-1:40 | Confirmed ATM fraud count for the recorded year. |
| 1:40-2:15 | Escalation proposal, exact destination, explicit confirmation. |
| 2:15-2:40 | Review queue and single confirmation audit event. |
| 2:40-2:55 | Twilio speech layer and pretrained model's constrained intent role. |
| 2:55-3:00 | Repository and working-demo access. |

Do not present fixture tests, local text rehearsal or prerecorded speech as live telephone/AI proof.
Eligibility and prizes are not guaranteed.
