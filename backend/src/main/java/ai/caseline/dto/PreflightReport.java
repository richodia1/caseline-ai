package ai.caseline.dto;

import java.util.List;

public record PreflightReport(
        boolean configurationValid,
        boolean remoteChecksRequested,
        boolean providerAccessVerified,
        boolean liveVoiceAvailable,
        List<PreflightCheck> checks,
        List<String> remainingManualChecks) {
    public PreflightReport {
        checks = List.copyOf(checks);
        remainingManualChecks = List.copyOf(remainingManualChecks);
    }

    public int exitCode() {
        return configurationValid && (!remoteChecksRequested || providerAccessVerified) ? 0 : 1;
    }
}
