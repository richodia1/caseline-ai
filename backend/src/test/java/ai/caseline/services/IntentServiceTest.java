package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.QueryIntent;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class IntentServiceTest {
    final Clock clock=Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"),ZoneOffset.UTC);
    final HttpClient client=mock(HttpClient.class);
    final JsonMapper json=new JsonMapper();
    IntentService service(String provider, boolean live) {
        return service(provider,"fixture-model",live);
    }
    IntentService service(String provider, String model, boolean live) {
        return new IntentService(client,new IntegrationProperties(null,null,new IntegrationProperties.Ai(provider,model,"fixture-key-not-real",null)),clock,live);
    }
    JsonNode requestBody(HttpRequest request) throws Exception {
        var body=HttpResponse.BodySubscribers.ofString(StandardCharsets.UTF_8);
        request.bodyPublisher().orElseThrow().subscribe(new Flow.Subscriber<ByteBuffer>() {
            @Override public void onSubscribe(Flow.Subscription subscription) { body.onSubscribe(subscription); }
            @Override public void onNext(ByteBuffer item) { body.onNext(List.of(item)); }
            @Override public void onError(Throwable error) { body.onError(error); }
            @Override public void onComplete() { body.onComplete(); }
        });
        return json.readTree(body.getBody().toCompletableFuture().get(1,TimeUnit.SECONDS));
    }
    @SuppressWarnings("unchecked") void response(int status, String body) throws Exception {
        HttpResponse<String> response=mock(HttpResponse.class); when(response.statusCode()).thenReturn(status); when(response.body()).thenReturn(body);
        when(client.send(any(HttpRequest.class),ArgumentMatchers.<HttpResponse.BodyHandler<String>>any())).thenReturn(response);
    }
    String intent() { return "{\"kind\":\"STATS\",\"caseId\":\"\",\"channel\":\"ATM\",\"year\":2026,\"outcome\":\"CONFIRMED\"}"; }
    @Test void rehearsalIsClearlyLabelledAndMakesNoExternalRequests() {
        var service=service("",false);
        assertThat(service.interpret("How many ATM fraud cases this year?",null).kind()).isEqualTo(QueryIntent.Kind.STATS);
        assertThat(service.mode()).isEqualTo("LOCAL_REHEARSAL"); verifyNoInteractions(client);
    }
    @Test void openaiUsesStructuredResponseAndFixedHost() throws Exception {
        response(200,json.writeValueAsString(Map.of("status","completed","output",List.of(Map.of("content",List.of(Map.of("type","output_text","text",intent())))))));
        assertThat(service("openai",true).interpret("ATM fraud count",null).outcome()).isEqualTo(QueryIntent.Outcome.CONFIRMED);
        var capture=ArgumentCaptor.forClass(HttpRequest.class); verify(client).send(capture.capture(),any());
        assertThat(capture.getValue().uri().toString()).isEqualTo("https://api.openai.com/v1/responses");
        assertThat(capture.getValue().timeout()).hasValue(java.time.Duration.ofSeconds(12));
        assertThat(requestBody(capture.getValue()).has("reasoning")).isFalse();
    }
    @Test void lunaDisablesReasoningAndPreservesStrictBoundedIntentContract() throws Exception {
        response(200,json.writeValueAsString(Map.of("status","completed","output",List.of(Map.of("content",List.of(Map.of("type","output_text","text",intent())))))));
        assertThat(service("openai","gpt-6-luna",true).interpret("ATM fraud count",null).kind()).isEqualTo(QueryIntent.Kind.STATS);
        var capture=ArgumentCaptor.forClass(HttpRequest.class); verify(client).send(capture.capture(),any());
        var body=requestBody(capture.getValue());
        assertThat(body.path("model").asString()).isEqualTo("gpt-6-luna");
        assertThat(body.path("reasoning").path("effort").asString()).isEqualTo("none");
        assertThat(body.path("max_output_tokens").asInt()).isEqualTo(600);
        assertThat(body.path("store").asBoolean()).isFalse();
        assertThat(body.path("text").path("format").path("strict").asBoolean()).isTrue();
        assertThat(body.path("text").path("format").path("schema").path("additionalProperties").asBoolean()).isFalse();
    }
    @Test void geminiUsesStructuredResponseWithoutPuttingApiKeyInUrl() throws Exception {
        response(200,json.writeValueAsString(Map.of("candidates",List.of(Map.of("finishReason","STOP","content",Map.of("parts",List.of(Map.of("text",intent()))))))));
        assertThat(service("gemini",true).interpret("ATM fraud count",null).year()).isEqualTo(2026);
        var capture=ArgumentCaptor.forClass(HttpRequest.class); verify(client).send(capture.capture(),any());
        assertThat(capture.getValue().uri().toString()).isEqualTo("https://generativelanguage.googleapis.com/v1beta/models/fixture-model:generateContent");
        assertThat(capture.getValue().headers().firstValue("x-goog-api-key")).contains("fixture-key-not-real");
        assertThat(requestBody(capture.getValue()).has("reasoning")).isFalse();
    }
    IntentService ollama(String key, String origin) {
        return new IntentService(client,new IntegrationProperties(null,null,
                new IntegrationProperties.Ai("ollama","llama3.2:3b",key,origin)),clock,true);
    }
    String ollamaResponse(String content) {
        return json.writeValueAsString(Map.of("done",true,"done_reason","stop",
                "message",Map.of("role","assistant","content",content)));
    }
    @ParameterizedTest @ValueSource(strings={"","fixture-key-must-not-be-sent"})
    void ollamaUsesLocalSchemaConstrainedInferenceWithoutAnyCredentials(String key) throws Exception {
        response(200,ollamaResponse(intent()));
        assertThat(ollama(key,"http://host.docker.internal:11434").interpret("ATM fraud count",null).outcome())
                .isEqualTo(QueryIntent.Outcome.CONFIRMED);
        var capture=ArgumentCaptor.forClass(HttpRequest.class); verify(client).send(capture.capture(),any());
        var request=capture.getValue(); var body=requestBody(request);
        assertThat(request.uri().toString()).isEqualTo("http://host.docker.internal:11434/api/chat");
        assertThat(request.timeout()).hasValue(java.time.Duration.ofSeconds(30));
        assertThat(request.headers().firstValue("Authorization")).isEmpty();
        assertThat(request.headers().firstValue("x-goog-api-key")).isEmpty();
        assertThat(body.toString()).doesNotContain("fixture-key-must-not-be-sent");
        assertThat(body.path("stream").asBoolean()).isFalse();
        assertThat(body.path("format").path("required").size()).isEqualTo(5);
        assertThat(body.path("format").path("properties").path("caseId").path("pattern").asString())
                .isEqualTo("^(CL-[0-9]{4,8})?$");
        assertThat(body.path("format").path("properties").path("year").path("minimum").asInt()).isEqualTo(2000);
        assertThat(body.path("options").path("num_predict").asInt()).isEqualTo(160);
        assertThat(body.path("messages").path(1).path("content").asString()).isEqualTo("ATM fraud count");
    }
    @Test void ollamaRejectsRemoteOriginBeforeSendingAnything() {
        assertThatThrownBy(() -> ollama("","https://attacker.invalid").interpret("question",null))
                .hasMessage("AI request unavailable");
        verifyNoInteractions(client);
    }
    @ParameterizedTest @ValueSource(strings={"{\"done\":false}","{\"done\":true,\"done_reason\":\"length\"}",
            "{\"done\":true,\"done_reason\":\"stop\",\"message\":{\"role\":\"user\",\"content\":\"{}\"}}"})
    void ollamaRefusesIncompleteOrNonAssistantResponses(String body) throws Exception {
        response(200,body);
        assertThatThrownBy(() -> ollama("",null).interpret("question",null)).hasMessage("AI request unavailable");
    }
    @ParameterizedTest @ValueSource(strings={"{\"kind\":\"STATS\",\"channel\":\"ATM\",\"year\":2026,\"outcome\":\"CONFIRMED\"}",
            "{\"kind\":\"STATS\",\"caseId\":\"\",\"channel\":\"ATM\",\"year\":\"2026\",\"outcome\":\"CONFIRMED\"}",
            "{\"kind\":\"STATS\",\"caseId\":\"\",\"channel\":\"ATM\",\"year\":2026,\"outcome\":\"CONFIRMED\",\"sql\":\"DELETE\"}"})
    void localOutputMustStillMatchTheExactIntentContract(String content) throws Exception {
        response(200,ollamaResponse(content));
        assertThatThrownBy(() -> ollama("",null).interpret("question",null)).hasMessage("AI request unavailable");
    }
    @Test void ollamaFailureDoesNotFallBackToACloudProvider() throws Exception {
        response(503,"private-provider-error");
        assertThatThrownBy(() -> ollama("",null).interpret("question",null)).hasMessage("AI request unavailable");
        var capture=ArgumentCaptor.forClass(HttpRequest.class); verify(client,times(1)).send(capture.capture(),any());
        assertThat(capture.getValue().uri().getHost()).isEqualTo("127.0.0.1");
    }
    @ParameterizedTest @ValueSource(strings={"{}","not-json","{\"status\":\"incomplete\"}","{\"status\":\"completed\",\"output\":[]}"})
    void malformedIncompleteOrRefusedOutputFailsClosed(String body) throws Exception {
        response(200,body);
        assertThatThrownBy(() -> service("openai",true).interpret("question",null)).hasMessage("AI request unavailable");
    }
    @ParameterizedTest @ValueSource(ints={401,429,500,503}) void noSilentRehearsalFallbackOnProviderError(int status) throws Exception {
        response(status,"fixture-key-not-real");
        assertThatThrownBy(() -> service("openai",true).interpret("question",null)).hasMessage("AI request unavailable");
    }
    @Test void unsafeModelIntentIsRejectedBeforeDatabaseAccess() throws Exception {
        response(200,json.writeValueAsString(Map.of("status","completed","output",List.of(Map.of("content",List.of(Map.of("type","output_text","text",intent().replace("STATS","DELETE"))))))));
        assertThatThrownBy(() -> service("openai",true).interpret("question",null)).hasMessage("AI request unavailable");
    }
}
