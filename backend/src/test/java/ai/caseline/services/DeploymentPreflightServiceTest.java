package ai.caseline.services;

import ai.caseline.cli.ProviderPreflightCommand;
import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.PreflightCheck;
import ai.caseline.enums.PreflightStatus;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DeploymentPreflightServiceTest {
    private final IntegrationProperties integrations = new IntegrationProperties("https://voice.caseline-demo.org",
            new IntegrationProperties.Twilio("AC" + "0".repeat(32), "1".repeat(32), "+15005550006"),
            new IntegrationProperties.Ai("openai", "demo-model", "fixture-key-not-real", null));
    private final ProviderAccessService access = mock(ProviderAccessService.class);

    @Test
    void missingDeploymentSettingsFailWithoutAnyProviderRequests() {
        var report = check(new MockEnvironment(), true);
        assertThat(report.configurationValid()).isFalse();
        assertThat(report.exitCode()).isEqualTo(1);
        assertThat(report.checks().stream().filter(c -> c.status() == PreflightStatus.FAILED)).hasSize(10);
        verifyNoInteractions(access);
    }

    @Test
    void acceptedOfflineSettingsNeverClaimConnectivityOrLiveVoice() {
        var report = check(environment(), false);
        assertThat(report.configurationValid()).isTrue();
        assertThat(report.exitCode()).isZero();
        assertThat(report.providerAccessVerified()).isFalse();
        assertThat(report.liveVoiceAvailable()).isFalse();
        assertThat(report.checks().stream().filter(c -> c.status() == PreflightStatus.PASSED)).hasSize(17);
        verifyNoInteractions(access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "different.caseline-demo.org", "https://voice.caseline-demo.org",
            "voice.caseline-demo.org/", "voice.caseline-demo.org:443", "voice.caseline-demo.org/path",
            "voice.caseline-demo.org?key=hidden", "voice.caseline-demo.org#hidden", "*.caseline-demo.org",
            "localhost", "127.0.0.1", " voice.caseline-demo.org", "voice.caseline-demo.org.",
            "voice.caseline-demo.org\nmalicious", "voice.-caseline-demo.org", "voice.case_line-demo.org"})
    void rejectsHostnameMismatchAndNonHostnameValues(String domain) {
        var report = check(environment().withProperty("caseline.domain", domain), true);
        assertThat(report.checks().getFirst().status()).isEqualTo(PreflightStatus.FAILED);
        assertThat(report.exitCode()).isEqualTo(1);
        verifyNoInteractions(access);
    }

    @Test
    void hostnameComparisonIsCaseInsensitive() {
        assertThat(check(environment().withProperty("caseline.domain", "VOICE.CASELINE-DEMO.ORG"), false)
                .configurationValid()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "practice-only-change-me", "read-only-change-me",
            "FIXTURE-CHANGE-ME-PASSWORD", "                "})
    void rejectsBothConsoleDefaultsAndInvalidPasswords(String password) {
        for (String property : List.of("caseline.operator-password", "caseline.viewer-password")) {
            assertThat(check(environment().withProperty(property, password), true).configurationValid()).isFalse();
        }
        verifyNoInteractions(access);
    }

    @Test
    void rejectsPasswordsExceedingBcryptByteLimitWithoutHashingOrTruncatingThem() {
        assertThat(check(environment().withProperty("caseline.operator-password", "x".repeat(73)), true)
                .configurationValid()).isFalse();
        String multiByte = Character.toString(0x20ac).repeat(25);
        assertThat(check(environment().withProperty("caseline.viewer-password", multiByte), true)
                .configurationValid()).isFalse();
        assertThat(check(environment().withProperty("caseline.viewer-password", "x".repeat(72)), false)
                .configurationValid()).isTrue();
        verifyNoInteractions(access);
    }

    @Test
    void rejectsDefaultDatabasePasswordAndPasswordReuse() {
        assertThat(check(environment().withProperty("spring.datasource.password", "local-database-only"), true)
                .configurationValid()).isFalse();
        for (String property : List.of("caseline.viewer-password", "spring.datasource.password")) {
            assertThat(check(environment().withProperty(property, "fixture-operator-password"), true)
                    .configurationValid()).isFalse();
        }
        assertThat(check(environment().withProperty("spring.datasource.password", "fixture-viewer-password"), true)
                .configurationValid()).isFalse();
        verifyNoInteractions(access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"server.servlet.session.cookie.secure", "caseline.ai-live", "caseline.voice-enabled"})
    void liveDeploymentRequiresExplicitlyEnabledSettings(String property) {
        for (String value : List.of("", "false", "not-a-boolean")) {
            assertThat(check(environment().withProperty(property, value), true).configurationValid()).isFalse();
        }
        verifyNoInteractions(access);
    }

    @Test
    void requiresPostgresConfigurationWithoutTryingToConnect() {
        assertThat(check(environment().withProperty("spring.datasource.url", "jdbc:h2:file:./.local/caseline"), true)
                .configurationValid()).isFalse();
        assertThat(check(environment().withProperty("spring.datasource.username", ""), true)
                .configurationValid()).isFalse();
        verifyNoInteractions(access);
    }

    @Test
    void explicitProviderChecksRunOnlyAfterDeploymentSettingsPass() {
        when(access.check(integrations)).thenReturn(List.of(
                new PreflightCheck("twilio_account_access", PreflightStatus.PASSED, "Fixture accepted."),
                new PreflightCheck("twilio_voice_number", PreflightStatus.PASSED, "Fixture accepted."),
                new PreflightCheck("ai_model_access", PreflightStatus.PASSED, "Fixture accepted.")));
        var report = check(environment(), true);
        assertThat(report.providerAccessVerified()).isTrue();
        assertThat(report.liveVoiceAvailable()).isFalse();
        assertThat(report.exitCode()).isZero();
        verify(access).check(integrations);
    }

    @Test
    void deploymentCommandOutputContainsNoConfiguredValues() {
        var env = environment();
        var output = new ByteArrayOutputStream();
        var command = new ProviderPreflightCommand(new ProviderPreflightService(integrations, access),
                new DeploymentPreflightService(env, integrations));
        assertThat(command.run(false, true, new PrintStream(output, true, StandardCharsets.UTF_8))).isZero();
        String text = output.toString(StandardCharsets.UTF_8);
        assertThat(new JsonMapper().readTree(text).path("configurationValid").asBoolean()).isTrue();
        assertThat(text).doesNotContain("fixture-operator-password", "fixture-viewer-password", "fixture-database-password",
                "voice.caseline-demo.org", "jdbc:postgresql://database:5432/caseline", integrations.ai().apiKey(),
                integrations.twilio().accountSid(), integrations.twilio().authToken(), integrations.twilio().phoneNumber());
        verifyNoInteractions(access);
    }

    private ai.caseline.dto.PreflightReport check(MockEnvironment env, boolean remote) {
        return new ProviderPreflightService(integrations, access)
                .check(remote, new DeploymentPreflightService(env, integrations).check());
    }

    private static MockEnvironment environment() {
        return new MockEnvironment()
                .withProperty("caseline.domain", "voice.caseline-demo.org")
                .withProperty("server.servlet.session.cookie.secure", "true")
                .withProperty("caseline.operator-password", "fixture-operator-password")
                .withProperty("caseline.viewer-password", "fixture-viewer-password")
                .withProperty("spring.datasource.password", "fixture-database-password")
                .withProperty("spring.datasource.url", "jdbc:postgresql://database:5432/caseline")
                .withProperty("spring.datasource.username", "caseline")
                .withProperty("caseline.ai-live", "true")
                .withProperty("caseline.voice-enabled", "true");
    }
}
