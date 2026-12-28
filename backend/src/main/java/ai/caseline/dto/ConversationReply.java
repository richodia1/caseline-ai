package ai.caseline.dto;

import java.util.List;

public record ConversationReply(String conversationId, String text, String mode, List<String> sources,
                                String caseId, boolean confirmationRequired) { }
