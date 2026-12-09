package ai.caseline;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SystemHttpTest {
    @LocalServerPort
    private int port;

    @Test
    void servesTheFoundationStatusAsJson() throws Exception {
        var response = get("/api/v1/system/status");
        var json = new JsonMapper().readTree(response.body());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("application/json");
        assertThat(json.path("application").asString()).isEqualTo("caseline-ai");
        assertThat(json.path("stage").asString()).isEqualTo("FOUNDATION");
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
    @ValueSource(strings = {"/actuator/env", "/actuator/configprops", "/actuator/beans", "/api/v1/voice"})
    void doesNotExposeConfigurationOrUnimplementedVoiceEndpoints(String path) throws Exception {
        assertThat(get(path).statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> get(String path) throws Exception {
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
