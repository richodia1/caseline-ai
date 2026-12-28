package ai.caseline;

import ai.caseline.cli.ProviderPreflightCommand;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

class DeploymentPreflightContextTest {
    @Test
    void bindsEffectiveApplicationSettingsWithoutStartingDatabaseOrWebServer() {
        new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(CaseLineApplication.PreflightApplication.class)
                .withPropertyValues(
                        "CASELINE_DOMAIN=voice.caseline-demo.org",
                        "CASELINE_PUBLIC_BASE_URL=https://voice.caseline-demo.org",
                        "TWILIO_ACCOUNT_SID=AC" + "0".repeat(32),
                        "TWILIO_AUTH_TOKEN=" + "1".repeat(32),
                        "TWILIO_PHONE_NUMBER=+15005550006",
                        "AI_PROVIDER=gemini", "AI_MODEL=demo-model", "AI_API_KEY=fixture-key-not-real",
                        "SESSION_COOKIE_SECURE=true", "CASELINE_AI_LIVE=true", "CASELINE_VOICE_ENABLED=true",
                        "CASELINE_OPERATOR_PASSWORD=fixture-operator-password",
                        "CASELINE_VIEWER_PASSWORD=fixture-viewer-password",
                        "DATABASE_PASSWORD=fixture-database-password",
                        "DATABASE_URL=jdbc:postgresql://unreachable.invalid:5432/caseline", "DATABASE_USER=caseline")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context.getBeanNamesForType(DataSource.class)).isEmpty();
                    assertThat(context.getBeanNamesForType(org.springframework.web.servlet.DispatcherServlet.class)).isEmpty();
                    var output = new ByteArrayOutputStream();
                    int exit = context.getBean(ProviderPreflightCommand.class).run(false, true, new PrintStream(output));
                    assertThat(exit).isZero();
                    var json = new JsonMapper().readTree(output.toString());
                    assertThat(json.path("checks").size()).isEqualTo(20);
                    assertThat(json.path("providerAccessVerified").asBoolean()).isFalse();
                    assertThat(json.path("liveVoiceAvailable").asBoolean()).isFalse();
                });
    }
}
