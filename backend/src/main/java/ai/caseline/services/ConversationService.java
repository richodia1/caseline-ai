package ai.caseline.services;

import ai.caseline.dto.ConversationReply;
import ai.caseline.dto.QueryIntent;
import ai.caseline.entities.CaseRecord;
import ai.caseline.enums.CaseStatus;
import ai.caseline.repositories.AuditRepository;
import ai.caseline.repositories.CaseRepository;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ConversationService {
    private final JdbcTemplate jdbc;
    private final CaseRepository cases;
    private final AuditRepository audit;
    private final IntentService intents;
    private final Clock clock;
    private final RateLimitService limits;
    public ConversationService(JdbcTemplate jdbc, CaseRepository cases, AuditRepository audit, IntentService intents,
                               Clock clock, RateLimitService limits) {
        this.jdbc = jdbc; this.cases = cases; this.audit = audit; this.intents = intents; this.clock = clock; this.limits = limits;
    }
    public String create(String owner, boolean canWrite, String transport) {
        limits.check("conversation:" + owner, 10);
        var id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO conversation (id,owner,can_write,transport,created_at) VALUES (?,?,?,?,?)", id, owner, canWrite, transport, OffsetDateTime.now(clock));
        return id;
    }
    public List<Map<String,Object>> history(String id, String owner) {
        own(id, owner, false);
        return jdbc.query("SELECT role,content,mode,created_at,id FROM conversation_turn WHERE conversation_id = ? "
                        + "ORDER BY CASE WHEN message_sequence IS NULL THEN 0 ELSE 1 END,message_sequence,created_at,id",
                (r,n) -> Map.<String,Object>of("role", r.getString(1), "content", r.getString(2), "mode", r.getString(3),
                        "at", r.getObject(4, OffsetDateTime.class).toInstant(), "id", r.getString(5)), id);
    }
    public List<Map<String,Object>> recent(String owner) {
        return jdbc.query("SELECT id,transport,created_at,turns FROM conversation WHERE owner = ? ORDER BY created_at DESC LIMIT 20",
                (r,n) -> Map.<String,Object>of("id", r.getString(1), "transport", r.getString(2),
                        "createdAt", r.getObject(3, OffsetDateTime.class).toInstant(), "turns", r.getInt(4)), owner);
    }
    private record Session(String current, boolean write, int turns, OffsetDateTime created, String transport) { }
    private Session own(String id, String owner, boolean lock) {
        return jdbc.query("SELECT * FROM conversation WHERE id = ? AND owner = ?" + (lock ? " FOR UPDATE" : ""),
                (r,n) -> new Session(r.getString("current_case"), r.getBoolean("can_write"), r.getInt("turns"),
                        r.getObject("created_at", OffsetDateTime.class), r.getString("transport")), id, owner).stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @Transactional
    public ConversationReply turn(String id, String owner, String question) {
        return processTurn(id, owner, question, "CONSOLE");
    }
    @Transactional
    public ConversationReply voiceTurn(String id, String owner, String question) {
        return processTurn(id, owner, question, "TWILIO");
    }
    private ConversationReply processTurn(String id, String owner, String question, String transport) {
        limits.check("turn:" + owner, 30);
        if (question == null || question.isBlank() || question.length() > 1000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
        var session = own(id, owner, true);
        if (!session.transport.equals(transport)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Use the conversation's original channel.");
        }
        if (session.turns >= 40 || session.created.plusHours(1).isBefore(OffsetDateTime.now(clock))) {
            throw new ResponseStatusException(HttpStatus.GONE, "Start a new session.");
        }
        jdbc.update("UPDATE conversation SET turns = turns + 1 WHERE id = ?", id);
        var normalized = question.strip().toLowerCase(java.util.Locale.ROOT).replaceAll("[.!?]+$", "");
        ConversationReply reply;
        if (normalized.equals("confirm escalation")) {
            reply = confirm(id, owner, session.write);
        } else if (normalized.equals("cancel") || normalized.equals("cancel escalation")) {
            jdbc.update("UPDATE case_action SET status = 'CANCELLED' WHERE conversation_id = ? AND status = 'PENDING'", id);
            reply = reply(id, "Pending escalation cancelled. No case was changed.", List.of(), session.current, false);
        } else {
            // An unrelated turn invalidates a previous proposal, avoiding confirmation of stale context.
            jdbc.update("UPDATE case_action SET status = 'CANCELLED' WHERE conversation_id = ? AND status = 'PENDING'", id);
            try { reply = resolve(id, owner, session, intents.interpret(question, session.current)); }
            catch (IllegalStateException e) {
                reply = new ConversationReply(id, "The AI service is unavailable. No case was changed. You can still inspect case evidence in the console.", "UNAVAILABLE", List.of(), session.current, false);
            }
        }
        saveTurn(id, "user", question, reply.mode(), session.turns * 2 + 1);
        saveTurn(id, "assistant", reply.text(), reply.mode(), session.turns * 2 + 2);
        return reply;
    }
    private ConversationReply resolve(String id, String owner, Session session, QueryIntent intent) {
        if (intent.kind() == QueryIntent.Kind.HELP) return reply(id,
                "I can read the latest case, explain recorded evidence, count cases by channel and calendar year, or propose an escalation. I cannot release payments or decide whether a transaction is fraudulent.", List.of(), session.current, false);
        if (intent.kind() == QueryIntent.Kind.STATS) {
            var from = Year.of(intent.year()).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
            var until = Year.of(intent.year() + 1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC);
            long count = cases.count(from, until, intent.channel(), intent.outcome().name());
            var label = switch (intent.outcome()) { case ALL -> "recorded cases (including cleared cases)"; case FLAGGED -> "flagged cases awaiting an outcome"; case CONFIRMED -> "analyst-confirmed fraud cases"; };
            audit.append(owner, "STATISTICS_READ", null, "UTC year " + intent.year() + "; channel " + intent.channel() + "; outcome " + intent.outcome() + "; count " + count);
            return reply(id, "There are " + count + " " + label + " for " + intent.channel() + " channels in " + intent.year()
                    + ". This is an exact database count, using case observation dates from January 1 inclusive to January 1 of the next year exclusive, UTC.",
                    List.of("fraud_case:year=" + intent.year() + ";channel=" + intent.channel() + ";outcome=" + intent.outcome()), session.current, false);
        }
        if (intent.kind() != QueryIntent.Kind.LATEST && intent.caseId().isEmpty()) {
            return reply(id, "Which case do you mean? Give a case ID or ask for the latest case first.", List.of(), session.current, false);
        }
        CaseRecord record = intent.kind() == QueryIntent.Kind.LATEST
                ? cases.latest(intent.channel(), intent.outcome().name()).orElse(null) : cases.find(intent.caseId()).orElse(null);
        if (record == null) return reply(id, "No matching case is recorded. I cannot infer missing evidence.", List.of(), session.current, false);
        jdbc.update("UPDATE conversation SET current_case = ? WHERE id = ?", record.id(), id);
        var sources = record.evidence().stream().map(CaseRecord.Evidence::id).toList();
        if (intent.kind() == QueryIntent.Kind.ESCALATE) {
            if (!session.write) return reply(id, "Your viewer role cannot escalate cases. No case was changed.", sources, record.id(), false);
            if (record.status() != CaseStatus.OPEN) return reply(id, record.id() + " is already " + record.status() + ". Only open cases can be escalated. No case was changed.", sources, record.id(), false);
            jdbc.update("INSERT INTO case_action VALUES (?,?,?,?,?,?,?)", UUID.randomUUID().toString(), id, record.id(), owner,
                    record.version(), "PENDING", OffsetDateTime.now(clock).plusMinutes(2));
            audit.append(owner, "ESCALATION_PROPOSED", record.id(), "Proposed referral to Fraud Operations. Awaiting explicit confirmation.");
            return reply(id, "Escalate " + record.id() + " to the Fraud Operations review queue? Say 'confirm escalation' within two minutes, or 'cancel'. No change has been made yet.", sources, record.id(), true);
        }
        audit.append(owner, "CASE_READ", record.id(), "Read recorded evidence; version " + record.version());
        var evidence = record.evidence().stream().map(e -> e.description() + " Source " + e.id() + ".").reduce("", (a,b) -> a + " " + b);
        return reply(id, record.id() + ": " + record.title() + ". Channel " + record.channel() + ", " + record.currency() + " " + record.amount()
                + ". Status " + record.status() + "." + evidence + (record.status() == CaseStatus.CONFIRMED
                ? " This outcome was recorded by an analyst, not decided by this assistant." : " A risk flag is not a confirmed fraud finding."), sources, record.id(), false);
    }
    private ConversationReply confirm(String id, String owner, boolean canWrite) {
        var actions = jdbc.queryForList("SELECT * FROM case_action WHERE conversation_id = ? AND owner = ? AND status = 'PENDING' FOR UPDATE", id, owner);
        if (!canWrite || actions.isEmpty()) return reply(id, "There is no pending escalation to confirm. No case was changed.", List.of(), null, false);
        var action = actions.getFirst();
        String actionId = (String) action.get("id"), caseId = (String) action.get("case_id");
        var expiry = jdbc.queryForObject("SELECT expires_at FROM case_action WHERE id = ?", OffsetDateTime.class, actionId);
        if (expiry.isBefore(OffsetDateTime.now(clock)) || !cases.escalate(caseId, ((Number) action.get("case_version")).intValue())) {
            jdbc.update("UPDATE case_action SET status = 'EXPIRED' WHERE id = ?", actionId);
            return reply(id, "The proposal expired or the case changed. Ask for a new escalation proposal. No case was changed by this confirmation.", List.of(caseId), caseId, false);
        }
        jdbc.update("UPDATE case_action SET status = 'CONFIRMED' WHERE id = ?", actionId);
        audit.append(owner, "ESCALATION_CONFIRMED", caseId, "Explicit confirmation received. Added to Fraud Operations review queue. No external notification sent.");
        return reply(id, caseId + " is now in the Fraud Operations review queue. The confirmation is in the audit trail. No payment or account was changed; no external notification was sent.", List.of(caseId), caseId, false);
    }
    private ConversationReply reply(String id, String text, List<String> sources, String caseId, boolean pending) {
        return new ConversationReply(id, text, intents.mode(), sources, caseId, pending);
    }
    private void saveTurn(String id, String role, String content, String mode, int sequence) {
        jdbc.update("INSERT INTO conversation_turn (id,conversation_id,role,content,mode,created_at,message_sequence) VALUES (?,?,?,?,?,?,?)",
                UUID.randomUUID().toString(), id, role, content, mode, OffsetDateTime.now(clock), sequence);
    }
    @Scheduled(fixedDelay = 3_600_000)
    public void purgeOldConversations() {
        jdbc.update("DELETE FROM conversation WHERE created_at < ?", OffsetDateTime.now(clock).minusDays(7));
    }
}
