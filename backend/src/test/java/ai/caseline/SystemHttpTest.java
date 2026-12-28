package ai.caseline;

import ai.caseline.config.IntegrationProperties;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:h2:mem:system;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "CASELINE_PUBLIC_BASE_URL=https://voice.caseline-demo.org",
        "TWILIO_ACCOUNT_SID=fixture-account-not-real",
        "TWILIO_AUTH_TOKEN=fixture-token-not-real",
        "TWILIO_PHONE_NUMBER=+15005550006",
        "AI_PROVIDER=openai",
        "AI_MODEL=demo-model",
        "AI_API_KEY=fixture-key-not-real"
})
class SystemHttpTest {
    @LocalServerPort
    private int port;

    @Autowired
    private IntegrationProperties properties;

    @Test
    void mapsEnvironmentStyleSettingsWithoutPreventingFoundationStartup() {
        assertThat(properties.publicBaseUrl()).isEqualTo("https://voice.caseline-demo.org");
        assertThat(properties.twilio().accountSid()).isEqualTo("fixture-account-not-real");
        assertThat(properties.twilio().authToken()).isEqualTo("fixture-token-not-real");
        assertThat(properties.twilio().phoneNumber()).isEqualTo("+15005550006");
        assertThat(properties.ai().provider()).isEqualTo("openai");
        assertThat(properties.ai().model()).isEqualTo("demo-model");
        assertThat(properties.ai().apiKey()).isEqualTo("fixture-key-not-real");
    }

    @Test
    void servesTheFoundationStatusAsJson() throws Exception {
        var response = get("/api/v1/system/status");
        var json = new JsonMapper().readTree(response.body());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("application/json");
        assertThat(json.path("application").asString()).isEqualTo("caseline-ai");
        assertThat(json.path("stage").asString()).isEqualTo("WORKSPACE");
        assertThat(json.path("liveVoiceAvailable").isBoolean()).isTrue();
        assertThat(json.path("liveVoiceAvailable").asBoolean()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"})
    void exposesOnlyMinimalHealthInformation(String path) throws Exception {
        var response = get(path);
        var json = new JsonMapper().readTree(response.body());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(json.path("status").asString()).isEqualTo("UP");
        assertThat(json.has("components")).isFalse();
        assertThat(json.has("details")).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/actuator/env", "/actuator/configprops", "/actuator/beans", "/api/v1/voice",
            "/api/v1/system/preflight", "/api/v1/providers"})
    void doesNotExposeConfigurationOrUnimplementedVoiceEndpoints(String path) throws Exception {
        assertThat(get(path).statusCode()).isEqualTo(401);
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.body()).doesNotContain("fixture-key-not-real", "fixture-token-not-real",
                    "fixture-account-not-real", "+15005550006");
            return response;
        }
    }
}
