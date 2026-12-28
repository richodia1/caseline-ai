package ai.caseline.repositories;

import ai.caseline.entities.CaseRecord;
import ai.caseline.entities.CaseRecord.Evidence;
import ai.caseline.enums.CaseStatus;
import ai.caseline.enums.Channel;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CaseRepository {
    private final JdbcTemplate jdbc;
    public CaseRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public List<CaseRecord> list() {
        return jdbc.query("SELECT * FROM fraud_case ORDER BY observed_at DESC, id DESC LIMIT 100", this::map);
    }
    public Optional<CaseRecord> find(String id) {
        return jdbc.query("SELECT * FROM fraud_case WHERE id = ?", this::map, id).stream().findFirst();
    }
    public Optional<CaseRecord> latest(Channel channel, String outcome) {
        return jdbc.query("SELECT * FROM fraud_case WHERE (? = 'ALL' OR channel = ?) "
                + "AND (? = 'ALL' OR (? = 'CONFIRMED' AND status = 'CONFIRMED') "
                + "OR (? = 'FLAGGED' AND status IN ('OPEN','ESCALATED'))) ORDER BY observed_at DESC, id DESC LIMIT 1",
                this::map, channel.name(), channel.name(), outcome, outcome, outcome).stream().findFirst();
    }
    public long count(Instant from, Instant until, Channel channel, String outcome) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM fraud_case WHERE observed_at >= ? AND observed_at < ? "
                + "AND (? = 'ALL' OR channel = ?) AND (? = 'ALL' OR (? = 'CONFIRMED' AND status = 'CONFIRMED') "
                + "OR (? = 'FLAGGED' AND status IN ('OPEN','ESCALATED')))", Long.class,
                from.atOffset(ZoneOffset.UTC), until.atOffset(ZoneOffset.UTC), channel.name(), channel.name(), outcome, outcome, outcome);
    }
    public boolean escalate(String id, int version) {
        return jdbc.update("UPDATE fraud_case SET status = 'ESCALATED', version = version + 1 "
                + "WHERE id = ? AND version = ? AND status = 'OPEN'", id, version) == 1;
    }
    private CaseRecord map(ResultSet rs, int row) throws SQLException {
        var id = rs.getString("id");
        var evidence = jdbc.query("SELECT * FROM evidence WHERE case_id = ? ORDER BY id",
                (r, n) -> new Evidence(r.getString("id"), r.getString("description"), r.getString("source")), id);
        return new CaseRecord(id, rs.getString("title"), Channel.valueOf(rs.getString("channel")),
                rs.getBigDecimal("amount"), rs.getString("currency"), CaseStatus.valueOf(rs.getString("status")),
                rs.getInt("risk"), rs.getObject("observed_at", OffsetDateTime.class).toInstant(), rs.getInt("version"), evidence);
    }
}
