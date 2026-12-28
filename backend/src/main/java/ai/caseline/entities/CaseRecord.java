package ai.caseline.entities;

import ai.caseline.enums.CaseStatus;
import ai.caseline.enums.Channel;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record CaseRecord(String id, String title, Channel channel, BigDecimal amount, String currency,
                         CaseStatus status, int risk, Instant observedAt, int version, List<Evidence> evidence) {
    public record Evidence(String id, String description, String source) { }
}
