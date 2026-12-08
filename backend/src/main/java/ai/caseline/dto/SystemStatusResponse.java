package ai.caseline.dto;

import ai.caseline.enums.ImplementationStage;

public record SystemStatusResponse(
        String application,
        ImplementationStage stage,
        boolean liveVoiceAvailable
) {
}
