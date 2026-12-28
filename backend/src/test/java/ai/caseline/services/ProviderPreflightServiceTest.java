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
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProviderPreflightServiceTest {
    private final ProviderAccessService access = mock(ProviderAccessService.class);

    @Test
    void missingConfigurationFailsWithoutNetworkRequestsEvenWhenRemoteChecksAreRequested() {
        var report = new ProviderPreflightService(new IntegrationProperties(null, null, null), access).check(true);

        assertThat(report.configurationValid()).isFalse();
        assertThat(report.providerAccessVerified()).isFalse();
        assertThat(report.liveVoiceAvailable()).isFalse();
        assertThat(report.exitCode()).isEqualTo(1);
        assertThat(report.checks().stream().filter(check -> check.status() == PreflightStatus.FAILED)).hasSize(7);
        assertThat(report.checks().stream().filter(check -> check.status() == PreflightStatus.NOT_RUN)).hasSize(3);
        verifyNoInteractions(access);
    }

    @Test
    void configurationCheckNeverClaimsLiveServiceAccessOrMakesNetworkRequests() {
        var report = new ProviderPreflightService(validProperties(), access).check(false);

        assertThat(report.configurationValid()).isTrue();
        assertThat(report.remoteChecksRequested()).isFalse();
        assertThat(report.providerAccessVerified()).isFalse();
        assertThat(report.liveVoiceAvailable()).isFalse();
        assertThat(report.exitCode()).isZero();
        assertThat(report.remainingManualChecks()).hasSize(4);
        verifyNoInteractions(access);
    }

    @Test
    void verifiedProviderAccessStillDoesNotClaimThatVoiceWorks() {
        var properties = validProperties();
        when(access.check(properties)).thenReturn(List.of(
                new PreflightCheck("twilio_account_access", PreflightStatus.PASSED, "Verified."),
                new PreflightCheck("twilio_voice_number", PreflightStatus.PASSED, "Verified."),
                new PreflightCheck("ai_model_access", PreflightStatus.PASSED, "Verified.")));

        var report = new ProviderPreflightService(properties, access).check(true);

        assertThat(report.providerAccessVerified()).isTrue();
        assertThat(report.liveVoiceAvailable()).isFalse();
        assertThat(report.exitCode()).isZero();
    }

    @Test
    void failedProviderAccessReturnsNonzeroExitCode() {
        var properties = validProperties();
        when(access.check(properties)).thenReturn(List.of(
                new PreflightCheck("ai_model_access", PreflightStatus.FAILED, "Rejected.")));

        var report = new ProviderPreflightService(properties, access).check(true);

        assertThat(report.configurationValid()).isTrue();
        assertThat(report.providerAccessVerified()).isFalse();
        assertThat(report.exitCode()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-a-url", "http://voice.caseline-demo.org", "https://localhost",
            "https://127.0.0.1", "https://192.168.1.1", "https://[::1]", "https://voice.local",
            "https://voice.test", "https://voice.example.org", "https://example.com",
            "https://name:secret@voice.caseline-demo.org", "https://voice.caseline-demo.org/callback",
            "https://voice.caseline-demo.org?token=secret", "https://voice.caseline-demo.org#fragment",
            "https://voice.caseline-demo.org:8080", "https://localhost.", "https://voice.example.org."})
    void rejectsOriginsThatCannotBeUsedAsThePublicDeploymentOrigin(String origin) {
        var valid = validProperties();
        var report = new ProviderPreflightService(new IntegrationProperties(origin, valid.twilio(), valid.ai()), access)
                .check(true);

        assertThat(report.configurationValid()).isFalse();
        assertThat(report.checks().getFirst().status()).isEqualTo(PreflightStatus.FAILED);
        verifyNoInteractions(access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://voice.caseline-demo.org", "https://voice.caseline-demo.org/",
            "https://voice.caseline-demo.org:443"})
    void acceptsPublicOriginSyntaxWithoutClaimingDnsOrTlsAreVerified(String origin) {
        var valid = validProperties();
        var report = new ProviderPreflightService(new IntegrationProperties(origin, valid.twilio(), valid.ai()), access)
                .check(false);

        assertThat(report.configurationValid()).isTrue();
        assertThat(report.providerAccessVerified()).isFalse();
        verifyNoInteractions(access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "anthropic", "OPENAI", "https://attacker.invalid"})
    void rejectsUnselectedOrUnsupportedProviders(String provider) {
        var valid = validProperties();
        var ai = new IntegrationProperties.Ai(provider, "demo-model", "fixture-key-not-real", null);
        assertThat(new ProviderPreflightService(new IntegrationProperties(valid.publicBaseUrl(), valid.twilio(), ai), access)
                .check(true).configurationValid()).isFalse();
        verifyNoInteractions(access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "models/demo-model", "../models", "https://attacker.invalid", "model?key=value"})
    void rejectsModelIdsThatCouldAlterTheRequestPath(String model) {
        var valid = validProperties();
        var ai = new IntegrationProperties.Ai("openai", model, "fixture-key-not-real", null);
        assertThat(new ProviderPreflightService(new IntegrationProperties(valid.publicBaseUrl(), valid.twilio(), ai), access)
                .check(true).configurationValid()).isFalse();
        verifyNoInteractions(access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "short", "'fixture-key'", "\"fixture-key\"", "key with spaces", "key\r\nheader"})
    void rejectsMalformedApiKeysWithoutSendingThem(String apiKey) {
        var valid = validProperties();
        var ai = new IntegrationProperties.Ai("gemini", "demo-model", apiKey, null);
        assertThat(new ProviderPreflightService(new IntegrationProperties(valid.publicBaseUrl(), valid.twilio(), ai), access)
                .check(true).configurationValid()).isFalse();
        verifyNoInteractions(access);
    }

    @Test
    void localOllamaDoesNotRequireAPaidProviderKey() {
        var valid = validProperties();
        var ai = new IntegrationProperties.Ai("ollama", "llama3.2:3b", "", "http://host.docker.internal:11434");
        var report = new ProviderPreflightService(new IntegrationProperties(valid.publicBaseUrl(), valid.twilio(), ai), access)
                .check(false);
        assertThat(report.configurationValid()).isTrue();
        assertThat(report.checks()).noneMatch(check -> check.name().equals("AI_API_KEY"));
        assertThat(report.providerAccessVerified()).isFalse();
        verifyNoInteractions(access);
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://attacker.invalid:11434", "http://127.0.0.1:11434/api"})
    void ollamaPreflightRejectsNonlocalOrPathBasedEndpoints(String origin) {
        var valid = validProperties();
        var ai = new IntegrationProperties.Ai("ollama", "llama3.2:3b", "", origin);
        assertThat(new ProviderPreflightService(new IntegrationProperties(valid.publicBaseUrl(), valid.twilio(), ai), access)
                .check(true).configurationValid()).isFalse();
        verifyNoInteractions(access);
    }

    @Test
    void ollamaCloudModelIsNotAcceptedForLocalOnlyConfiguration() {
        var valid = validProperties();
        var ai = new IntegrationProperties.Ai("ollama", "model:cloud", "", null);
        assertThat(new ProviderPreflightService(new IntegrationProperties(valid.publicBaseUrl(), valid.twilio(), ai), access)
                .check(true).configurationValid()).isFalse();
        verifyNoInteractions(access);
    }

    @Test
    void rejectsInvalidTwilioConfiguration() {
        var valid = validProperties();
        var twilio = new IntegrationProperties.Twilio("SK-not-an-account", "not-an-auth-token", "020 1234 5678");
        var report = new ProviderPreflightService(new IntegrationProperties(valid.publicBaseUrl(), twilio, valid.ai()), access)
                .check(true);

        assertThat(report.checks().subList(1, 4)).allMatch(check -> check.status() == PreflightStatus.FAILED);
        verifyNoInteractions(access);
    }

    @Test
    void consoleReportAndConfigurationToStringNeverContainSecretValues() {
        var properties = validProperties();
        var output = new ByteArrayOutputStream();
        var deployment = mock(DeploymentPreflightService.class);
        var command = new ProviderPreflightCommand(new ProviderPreflightService(properties, access), deployment);

        int exitCode = command.run(false, new PrintStream(output, true, StandardCharsets.UTF_8));
        String text = output.toString(StandardCharsets.UTF_8);
        var json = new JsonMapper().readTree(text);

        assertThat(exitCode).isZero();
        assertThat(json.path("configurationValid").asBoolean()).isTrue();
        assertThat(json.path("liveVoiceAvailable").asBoolean()).isFalse();
        assertThat(text + properties + properties.twilio() + properties.ai())
                .doesNotContain(properties.twilio().accountSid(), properties.twilio().authToken(),
                        properties.twilio().phoneNumber(), properties.ai().apiKey(), properties.publicBaseUrl());
        verifyNoInteractions(deployment);
    }

    private static IntegrationProperties validProperties() {
        return new IntegrationProperties("https://voice.caseline-demo.org",
                new IntegrationProperties.Twilio("AC" + "0".repeat(32), "1".repeat(32), "+15005550006"),
                new IntegrationProperties.Ai("openai", "demo-model", "fixture-key-not-real", null));
    }
}
