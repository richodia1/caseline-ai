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
        return new IntentService(client,new IntegrationProperties(null,null,new IntegrationProperties.Ai(provider,model,"fixture-key-not-real")),clock,live);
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
