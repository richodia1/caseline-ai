package ai.caseline.services;

import ai.caseline.dto.SystemStatusResponse;
import ai.caseline.enums.ImplementationStage;
import org.springframework.stereotype.Service;

@Service
public class SystemStatusService {
    public SystemStatusResponse getStatus() {
        return new SystemStatusResponse("caseline-ai", ImplementationStage.FOUNDATION, false);
    }
}
