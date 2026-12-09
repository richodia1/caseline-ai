package ai.caseline.services;

import ai.caseline.enums.ImplementationStage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SystemStatusServiceTest {
    @Test
    void reportsFoundationWithoutAdvertisingLiveVoice() {
        var status = new SystemStatusService().getStatus();

        assertThat(status.application()).isEqualTo("caseline-ai");
        assertThat(status.stage()).isEqualTo(ImplementationStage.FOUNDATION);
        assertThat(status.liveVoiceAvailable()).isFalse();
    }
}
