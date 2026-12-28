package ai.caseline.entities;

import java.time.Instant;

public record AuditEvent(String id, String actor, String action, String caseId, String detail, Instant occurredAt) { }
