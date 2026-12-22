package ai.caseline.config;

import java.net.http.HttpClient;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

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
