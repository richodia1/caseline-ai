package ai.caseline.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IntegrationPropertiesTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfiguration.class);

    @Test
    void missingSettingsBindToEmptyValuesWithoutBreakingTheFoundationApi() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            var properties = context.getBean(IntegrationProperties.class);
            assertThat(properties.publicBaseUrl()).isEmpty();
            assertThat(properties.twilio().authToken()).isEmpty();
            assertThat(properties.ai().apiKey()).isEmpty();
            assertThat(properties.ai().ollamaOrigin().toString()).isEqualTo("http://127.0.0.1:11434");
        });
    }

    @Test
    void bindsAllProviderSettings() {
        runner.withPropertyValues(
                "caseline.integrations.public-base-url=https://voice.caseline-demo.org",
                "caseline.integrations.twilio.account-sid=fixture-sid",
                "caseline.integrations.twilio.auth-token=fixture-token",
                "caseline.integrations.twilio.phone-number=+15005550006",
                "caseline.integrations.ai.provider=gemini",
                "caseline.integrations.ai.model=demo-model",
                "caseline.integrations.ai.api-key=fixture-key-not-real")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var properties = context.getBean(IntegrationProperties.class);
                    assertThat(properties.publicBaseUrl()).isEqualTo("https://voice.caseline-demo.org");
                    assertThat(properties.twilio().accountSid()).isEqualTo("fixture-sid");
                    assertThat(properties.twilio().authToken()).isEqualTo("fixture-token");
                    assertThat(properties.twilio().phoneNumber()).isEqualTo("+15005550006");
                    assertThat(properties.ai().provider()).isEqualTo("gemini");
                    assertThat(properties.ai().model()).isEqualTo("demo-model");
                    assertThat(properties.ai().apiKey()).isEqualTo("fixture-key-not-real");
                });
    }

    @Test
    void bindsOllamaWithoutAnApiKey() {
        runner.withPropertyValues("caseline.integrations.ai.provider=ollama",
                "caseline.integrations.ai.model=llama3.2:3b",
                "caseline.integrations.ai.ollama-base-url=http://host.docker.internal:11434")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    var ai = context.getBean(IntegrationProperties.class).ai();
                    assertThat(ai.apiKey()).isEmpty();
                    assertThat(ai.model()).isEqualTo("llama3.2:3b");
                    assertThat(ai.ollamaOrigin().resolve("/api/chat").toString())
                            .isEqualTo("http://host.docker.internal:11434/api/chat");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:11434", "http://localhost:11434",
            "http://host.docker.internal:11434", "http://ollama:11434"})
    void acceptsOnlySupportedLocalOllamaOrigins(String origin) {
        var ai = new IntegrationProperties.Ai("ollama", "llama3.2:3b", "", origin);
        assertThat(ai.validOllamaOrigin()).isTrue();
        assertThat(ai.ollamaOrigin().getPort()).isEqualTo(11434);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://ollama.com", "http://attacker.invalid:11434", "http://127.0.0.1:80",
            "http://127.0.0.1:11434/api", "http://user:secret@localhost:11434",
            "http://localhost:11434?key=secret", "http://localhost:11434#fragment"})
    void refusesRemoteOrDecoratedOllamaOrigins(String origin) {
        var ai = new IntegrationProperties.Ai("ollama", "llama3.2:3b", "", origin);
        assertThat(ai.validOllamaOrigin()).isFalse();
        assertThatThrownBy(ai::ollamaOrigin).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void httpClientDoesNotRedirectCredentialsAndBoundsConnectionTime() {
        try (var client = new ProviderHttpConfiguration().providerHttpClient()) {
            assertThat(client.followRedirects()).isEqualTo(HttpClient.Redirect.NEVER);
            assertThat(client.connectTimeout()).contains(Duration.ofSeconds(5));
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(IntegrationProperties.class)
    static class TestConfiguration {
    }
}
