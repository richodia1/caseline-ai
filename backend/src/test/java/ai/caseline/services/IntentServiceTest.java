package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.QueryIntent;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class IntentServiceTest {
    final Clock clock=Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"),ZoneOffset.UTC);
    final HttpClient client=mock(HttpClient.class);
    final JsonMapper json=new JsonMapper();
    IntentService service(String provider, boolean live) {
        return new IntentService(client,new IntegrationProperties(null,null,new IntegrationProperties.Ai(provider,"fixture-model","fixture-key-not-real")),clock,live);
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
    }
    @Test void geminiUsesStructuredResponseWithoutPuttingApiKeyInUrl() throws Exception {
        response(200,json.writeValueAsString(Map.of("candidates",List.of(Map.of("finishReason","STOP","content",Map.of("parts",List.of(Map.of("text",intent()))))))));
        assertThat(service("gemini",true).interpret("ATM fraud count",null).year()).isEqualTo(2026);
        var capture=ArgumentCaptor.forClass(HttpRequest.class); verify(client).send(capture.capture(),any());
        assertThat(capture.getValue().uri().toString()).isEqualTo("https://generativelanguage.googleapis.com/v1beta/models/fixture-model:generateContent");
        assertThat(capture.getValue().headers().firstValue("x-goog-api-key")).contains("fixture-key-not-real");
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
