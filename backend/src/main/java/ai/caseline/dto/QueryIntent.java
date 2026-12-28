package ai.caseline.dto;

import ai.caseline.enums.Channel;

public record QueryIntent(Kind kind, String caseId, Channel channel, int year, Outcome outcome) {
    public enum Kind { LATEST, CASE, STATS, ESCALATE, HELP }
    public enum Outcome { ALL, FLAGGED, CONFIRMED }
}
