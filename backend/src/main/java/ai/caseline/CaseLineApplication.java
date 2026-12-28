package ai.caseline;

import ai.caseline.cli.ProviderPreflightCommand;
import ai.caseline.config.IntegrationProperties;
import java.util.Arrays;
import java.util.Map;
import org.springframework.boot.Banner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import ai.caseline.config.ProviderHttpConfiguration;
import ai.caseline.services.ProviderAccessService;
import ai.caseline.services.ProviderPreflightService;
import ai.caseline.services.DeploymentPreflightService;

@SpringBootApplication
@EnableConfigurationProperties(IntegrationProperties.class)
public class CaseLineApplication {
    public static void main(String[] args) {
        if ((Arrays.asList(args).contains("--check-providers") || Arrays.asList(args).contains("--deployment"))
                && !Arrays.asList(args).contains("--preflight")) {
            System.err.println("Use --preflight with --deployment or --check-providers; these options do not start a server.");
            System.exit(2);
        }
        var application = new SpringApplication(Arrays.asList(args).contains("--preflight") ? PreflightApplication.class : CaseLineApplication.class);
        if (!Arrays.asList(args).contains("--preflight")) {
            application.run(args);
            return;
        }

        application.setWebApplicationType(WebApplicationType.NONE);
        application.setBannerMode(Banner.Mode.OFF);
        application.setLogStartupInfo(false);
        application.setDefaultProperties(Map.of("logging.level.root", "OFF"));
        int exitCode;
        try (var context = application.run(args)) {
            exitCode = context.getBean(ProviderPreflightCommand.class)
                    .run(Arrays.asList(args).contains("--check-providers"), Arrays.asList(args).contains("--deployment"), System.out);
        }
        System.exit(exitCode);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(IntegrationProperties.class)
    @Import({ProviderHttpConfiguration.class, ProviderAccessService.class, ProviderPreflightService.class,
            DeploymentPreflightService.class, ProviderPreflightCommand.class})
    static class PreflightApplication { }
}
