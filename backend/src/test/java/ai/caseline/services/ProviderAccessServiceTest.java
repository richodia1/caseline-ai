package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.enums.PreflightStatus;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ProviderAccessServiceTest {
    private final HttpClient client = mock(HttpClient.class);
    private final List<HttpRequest> requests = new ArrayList<>();
    private final List<HttpResponse<String>> responses = new ArrayList<>();
    private final ProviderAccessService service = new ProviderAccessService(client);

    @BeforeEach
    void configureTransport() throws Exception {
        when(client.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenAnswer(invocation -> {
                    requests.add(invocation.getArgument(0));
                    return responses.get(requests.size() - 1);
                });
    }

    @Test
    void checksTwilioAndOpenaiUsingOnlyBoundedReadOnlyRequests() {
        validTwilioResponses();
        responses.add(response(200, "{\"id\":\"demo-model\",\"object\":\"model\"}"));

        var result = service.check(properties("openai"));

        assertThat(result).allMatch(check -> check.status() == PreflightStatus.PASSED);
        assertThat(requests).hasSize(3).allSatisfy(request -> {
            assertThat(request.method()).isEqualTo("GET");
            assertThat(request.timeout()).contains(Duration.ofSeconds(10));
            assertThat(request.bodyPublisher()).isEmpty();
            assertThat(request.uri().getScheme()).isEqualTo("https");
        });
        assertThat(requests.get(0).uri().getHost()).isEqualTo("api.twilio.com");
        assertThat(requests.get(1).uri().getRawQuery()).isEqualTo("PhoneNumber=%2B15005550006&PageSize=1");
        assertThat(requests.get(2).uri().toString()).isEqualTo("https://api.openai.com/v1/models/demo-model");
        assertThat(requests.get(2).headers().firstValue("Authorization")).contains("Bearer fixture-key-not-real");
        assertThat(result.toString()).doesNotContain("fixture-key-not-real", "+15005550006", "1".repeat(32));
    }

    @Test
    void checksGeminiWithoutPuttingItsKeyInTheUrl() {
        validTwilioResponses();
        responses.add(response(200, "{\"name\":\"models/demo-model\",\"supportedGenerationMethods\":[\"generateContent\"]}"));

        var result = service.check(properties("gemini"));

        assertThat(result).allMatch(check -> check.status() == PreflightStatus.PASSED);
        var request = requests.getLast();
        assertThat(request.uri().toString()).isEqualTo("https://generativelanguage.googleapis.com/v1beta/models/demo-model");
        assertThat(request.uri().getRawQuery()).isNull();
        assertThat(request.headers().firstValue("x-goog-api-key")).contains("fixture-key-not-real");
        assertThat(request.headers().firstValue("Authorization")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(ints = {301, 302, 401, 403, 404, 429, 500, 503})
    void treatsProviderFailuresAsFailuresWithoutPrintingResponseBodies(int status) {
        for (int i = 0; i < 3; i++) {
            responses.add(response(status, "private-body-with-fixture-key-not-real"));
        }

        var result = service.check(properties("openai"));

        assertThat(result).allMatch(check -> check.status() == PreflightStatus.FAILED);
        assertThat(result.toString()).contains("HTTP " + status).doesNotContain("private-body", "fixture-key-not-real");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "not-json fixture-key-not-real", "{}", "null", "[]"})
    void malformedOrIncompleteSuccessfulResponsesDoNotPass(String body) {
        for (int i = 0; i < 3; i++) {
            responses.add(response(200, body));
        }

        var result = service.check(properties("openai"));

        assertThat(result).allMatch(check -> check.status() == PreflightStatus.FAILED);
        assertThat(result.toString()).doesNotContain("fixture-key-not-real");
    }

    @Test
    void rejectsInactiveAccountAndNumberFromAnotherAccount() {
        responses.add(response(200, "{\"sid\":\"AC" + "0".repeat(32) + "\",\"status\":\"suspended\"}"));
        responses.add(response(200, "{\"incoming_phone_numbers\":[{\"phone_number\":\"+15005550006\","
                + "\"account_sid\":\"AC" + "2".repeat(32) + "\",\"capabilities\":{\"voice\":true}}]}"));
        responses.add(response(200, "{\"id\":\"demo-model\",\"object\":\"model\"}"));

        var result = service.check(properties("openai"));

        assertThat(result.subList(0, 2)).allMatch(check -> check.status() == PreflightStatus.FAILED);
        assertThat(result.getLast().status()).isEqualTo(PreflightStatus.PASSED);
    }

    @Test
    void rejectsANumberWithoutVoiceCapability() {
        validTwilioResponses();
        responses.set(1, response(200, "{\"incoming_phone_numbers\":[{\"phone_number\":\"+15005550006\","
                + "\"account_sid\":\"AC" + "0".repeat(32) + "\",\"capabilities\":{\"voice\":false}}]}"));
        responses.add(response(200, "{\"id\":\"demo-model\",\"object\":\"model\"}"));

        assertThat(service.check(properties("openai")).get(1).status()).isEqualTo(PreflightStatus.FAILED);
    }

    @Test
    void ollamaMetadataRequestReadsInstalledModelsWithoutCredentialsOrGeneration() {
        validTwilioResponses();
        responses.add(response(200, "{\"models\":[{\"name\":\"llama3.2:3b\",\"size\":2000000000}]}"));
        var valid = properties("openai");
        var ai = new IntegrationProperties.Ai("ollama", "llama3.2:3b", "ignored-fixture-key", null);
        var result = service.check(new IntegrationProperties(valid.publicBaseUrl(), valid.twilio(), ai));
        assertThat(result).allMatch(check -> check.status() == PreflightStatus.PASSED);
        var request = requests.getLast();
        assertThat(request.uri().toString()).isEqualTo("http://127.0.0.1:11434/api/tags");
        assertThat(request.method()).isEqualTo("GET");
        assertThat(request.headers().firstValue("Authorization")).isEmpty();
        assertThat(request.headers().firstValue("x-goog-api-key")).isEmpty();
        assertThat(request.bodyPublisher()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"models\":[]}", "{\"models\":[{\"name\":\"another-model\",\"size\":1234}]}",
            "{\"models\":[{\"name\":\"demo-model\",\"size\":0}]}",
            "{\"models\":[{\"name\":\"demo-model\",\"size\":1234,\"remote_host\":\"https://ollama.com\"}]}"})
    void ollamaRequiresAnInstalledLocalModel(String body) {
        validTwilioResponses(); responses.add(response(200, body));
        assertThat(service.check(properties("ollama")).getLast().status()).isEqualTo(PreflightStatus.FAILED);
    }

    @Test
    void rejectsGeminiModelsWithoutTextGeneration() {
        validTwilioResponses();
        responses.add(response(200, "{\"name\":\"models/demo-model\",\"supportedGenerationMethods\":[\"embedContent\"]}"));

        assertThat(service.check(properties("gemini")).getLast().status()).isEqualTo(PreflightStatus.FAILED);
    }

    @Test
    void networkErrorsDoNotLeakExceptionMessages() throws Exception {
        when(client.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenThrow(new IOException("fixture-key-not-real"));

        var result = service.check(properties("openai"));

        assertThat(result).allMatch(check -> check.status() == PreflightStatus.FAILED);
        assertThat(result.toString()).doesNotContain("fixture-key-not-real");
    }

    @Test
    void interruptionIsPreservedAndDoesNotTriggerFurtherRequests() throws Exception {
        when(client.send(any(HttpRequest.class), ArgumentMatchers.<HttpResponse.BodyHandler<String>>any()))
                .thenThrow(new InterruptedException("fixture-key-not-real"));
        try {
            var result = service.check(properties("openai"));
            assertThat(Thread.currentThread().isInterrupted()).isTrue();
            assertThat(result).allMatch(check -> check.status() == PreflightStatus.FAILED);
            assertThat(result.toString()).doesNotContain("fixture-key-not-real");
        } finally {
            Thread.interrupted();
        }
    }

    private void validTwilioResponses() {
        responses.add(response(200, "{\"sid\":\"AC" + "0".repeat(32) + "\",\"status\":\"active\"}"));
        responses.add(response(200, "{\"incoming_phone_numbers\":[{\"phone_number\":\"+15005550006\","
                + "\"account_sid\":\"AC" + "0".repeat(32) + "\",\"capabilities\":{\"voice\":true}}]}"));
    }

    private static IntegrationProperties properties(String provider) {
        return new IntegrationProperties("https://voice.caseline-demo.org",
                new IntegrationProperties.Twilio("AC" + "0".repeat(32), "1".repeat(32), "+15005550006"),
                new IntegrationProperties.Ai(provider, "demo-model", "fixture-key-not-real", null));
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<String> response(int status, String body) {
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body);
        return response;
    }
}
