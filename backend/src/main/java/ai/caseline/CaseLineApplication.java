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

@SpringBootApplication
@EnableConfigurationProperties(IntegrationProperties.class)
public class CaseLineApplication {
    public static void main(String[] args) {
        if (Arrays.asList(args).contains("--check-providers") && !Arrays.asList(args).contains("--preflight")) {
            System.err.println("Use --preflight --check-providers for read-only provider checks.");
            System.exit(2);
        }
        var application = new SpringApplication(CaseLineApplication.class);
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
                    .run(Arrays.asList(args).contains("--check-providers"), System.out);
        }
        System.exit(exitCode);
    }
}
