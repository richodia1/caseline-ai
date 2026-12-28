package ai.caseline;

import ai.caseline.dto.QueryIntent;
import ai.caseline.enums.Channel;
import ai.caseline.services.IntentService;
import ai.caseline.services.VoiceAccessService;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.datasource.url=jdbc:h2:mem:voice;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "caseline.demo=true", "caseline.ai-live=true", "caseline.voice-enabled=true",
        "server.servlet.session.cookie.secure=true",
        "caseline.operator-password=fixture-operator-password-only", "caseline.viewer-password=fixture-viewer-password-only",
        "CASELINE_PUBLIC_BASE_URL=https://voice.caseline-demo.org", "TWILIO_ACCOUNT_SID=AC00000000000000000000000000000000",
        "TWILIO_AUTH_TOKEN=11111111111111111111111111111111", "TWILIO_PHONE_NUMBER=+15005550006",
        "AI_PROVIDER=openai", "AI_MODEL=fixture-model", "AI_API_KEY=fixture-key-not-real"
})
class VoiceRouteTest {
    @LocalServerPort int port;
    @Autowired VoiceAccessService access;
    @MockitoBean IntentService intents;
    static final String CALL="CA"+"2".repeat(32);

    @Test void signedWebhookAccessGateAndRealLocalWebsocketCompleteAFixtureTurn() throws Exception {
        when(intents.mode()).thenReturn("LIVE_AI");
        when(intents.interpret(anyString(),nullable(String.class))).thenReturn(new QueryIntent(QueryIntent.Kind.LATEST,"",Channel.ALL,2026,QueryIntent.Outcome.ALL));
        try(var client=new VoiceProtocolClient(port)) {
            var externalUrl=client.exchange(CALL,access.issue("operator",true).code());
            try(var relay=client.connect(externalUrl,CALL)) {
                assertThat(relay.turn("latest case",5)).contains("CL-1006");
            }
            assertThatThrownBy(() -> client.connect(externalUrl,CALL))
                    .hasCauseInstanceOf(java.net.http.WebSocketHandshakeException.class);
        }
    }
    @Test void unsignedHttpAndWebsocketRequestsAreRejected() throws Exception {
        try(var client=new VoiceProtocolClient(port)) {
            assertThat(client.webhook("/twilio/voice",Map.of("AccountSid",VoiceProtocolClient.ACCOUNT,"To",VoiceProtocolClient.NUMBER),"invalid")
                    .statusCode()).isEqualTo(403);
            assertThatThrownBy(client::connectUnsigned).hasCauseInstanceOf(java.net.http.WebSocketHandshakeException.class);
        }
    }
}
