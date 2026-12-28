package ai.caseline.cli;

import ai.caseline.services.ProviderPreflightService;
import ai.caseline.services.DeploymentPreflightService;
import java.io.PrintStream;
import java.util.List;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

@Component
public class ProviderPreflightCommand {
    private final ProviderPreflightService service;
    private final DeploymentPreflightService deployment;

    public ProviderPreflightCommand(ProviderPreflightService service, DeploymentPreflightService deployment) {
        this.service = service;
        this.deployment = deployment;
    }

    public int run(boolean checkProviders, PrintStream output) {
        return run(checkProviders, false, output);
    }

    public int run(boolean checkProviders, boolean checkDeployment, PrintStream output) {
        var report = service.check(checkProviders, checkDeployment ? deployment.check() : List.of());
        output.println(new JsonMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report));
        return report.exitCode();
    }
}
