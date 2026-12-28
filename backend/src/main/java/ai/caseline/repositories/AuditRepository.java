package ai.caseline.repositories;

import ai.caseline.entities.AuditEvent;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    public AuditRepository(JdbcTemplate jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }
    public void append(String actor, String action, String caseId, String detail) {
        jdbc.update("INSERT INTO audit_event VALUES (?,?,?,?,?,?)", UUID.randomUUID().toString(), actor,
                action, caseId, detail, OffsetDateTime.now(clock));
    }
    public List<AuditEvent> recent() {
        return jdbc.query("SELECT * FROM audit_event ORDER BY occurred_at DESC, id DESC LIMIT 100",
                (r,n) -> new AuditEvent(r.getString("id"), r.getString("actor"), r.getString("action"),
                        r.getString("case_id"), r.getString("detail"), r.getObject("occurred_at", OffsetDateTime.class).toInstant()));
    }
}
