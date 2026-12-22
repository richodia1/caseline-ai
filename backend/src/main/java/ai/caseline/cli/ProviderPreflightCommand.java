package ai.caseline.cli;

import ai.caseline.services.ProviderPreflightService;
import java.io.PrintStream;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class ProviderPreflightCommand {
    private final ProviderPreflightService service;

    public ProviderPreflightCommand(ProviderPreflightService service) {
        this.service = service;
    }

    public int run(boolean checkProviders, PrintStream output) {
        var report = service.check(checkProviders);
        output.println(new JsonMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report));
        return report.exitCode();
    }
}
