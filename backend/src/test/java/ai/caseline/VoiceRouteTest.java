package ai.caseline;

import ai.caseline.dto.QueryIntent;
import ai.caseline.enums.Channel;
import ai.caseline.services.IntentService;
import ai.caseline.services.VoiceAccessService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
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
    static final String ACCOUNT="AC"+"0".repeat(32), CALL="CA"+"2".repeat(32);
    String sign(String url, Map<String,String> form) throws Exception {
        var payload=new StringBuilder(url); new java.util.TreeMap<>(form).forEach((k,v)->payload.append(k).append(v));
        var mac=javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec("1".repeat(32).getBytes(StandardCharsets.UTF_8),"HmacSHA1"));
        return java.util.Base64.getEncoder().encodeToString(mac.doFinal(payload.toString().getBytes(StandardCharsets.UTF_8)));
    }
    HttpResponse<String> webhook(HttpClient client, String path, Map<String,String> form, String signature) throws Exception {
        String body=form.entrySet().stream().map(e->URLEncoder.encode(e.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(e.getValue(),StandardCharsets.UTF_8)).collect(java.util.stream.Collectors.joining("&"));
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path))
                .header("X-Twilio-Signature",signature).header("Content-Type","application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    @Test void signedWebhookAccessGateAndRealLocalWebsocketCompleteAFixtureTurn() throws Exception {
        when(intents.mode()).thenReturn("LIVE_AI");
        when(intents.interpret(anyString(),nullable(String.class))).thenReturn(new QueryIntent(QueryIntent.Kind.LATEST,"",Channel.ALL,2026,QueryIntent.Outcome.ALL));
        try(var client=HttpClient.newHttpClient()) {
            var form=Map.of("AccountSid",ACCOUNT,"CallSid",CALL,"To","+15005550006");
            var incoming=webhook(client,"/twilio/voice",form,sign("https://voice.caseline-demo.org/twilio/voice",form));
            assertThat(incoming.statusCode()).isEqualTo(200); assertThat(incoming.body()).contains("Gather","numDigits=\"8\"");
            var code=access.issue("operator",true);
            var exchange=Map.of("AccountSid",ACCOUNT,"CallSid",CALL,"To","+15005550006","Digits",code.code());
            var connected=webhook(client,"/twilio/voice/access",exchange,sign("https://voice.caseline-demo.org/twilio/voice/access",exchange));
            assertThat(connected.statusCode()).isEqualTo(200);
            var document=javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new java.io.ByteArrayInputStream(connected.body().getBytes(StandardCharsets.UTF_8)));
            var relay=(org.w3c.dom.Element)document.getElementsByTagName("ConversationRelay").item(0);
            assertThat(relay).isNotNull(); String externalUrl=relay.getAttribute("url"); String path=URI.create(externalUrl).getPath();
            var received=new LinkedBlockingQueue<String>();
            var socket=client.newWebSocketBuilder().header("X-Twilio-Signature",sign(externalUrl,Map.of()))
                    .buildAsync(URI.create("ws://127.0.0.1:"+port+path),new WebSocket.Listener() {
                        final StringBuilder parts=new StringBuilder();
                        @Override public void onOpen(WebSocket ws) { ws.request(1); }
                        @Override public CompletionStage<?> onText(WebSocket ws, CharSequence text, boolean last) {
                            parts.append(text); if(last) {received.add(parts.toString());parts.setLength(0);} ws.request(1);return null;
                        }
                    }).get(5,TimeUnit.SECONDS);
            try {
                socket.sendText("{\"type\":\"setup\",\"callSid\":\""+CALL+"\",\"accountSid\":\""+ACCOUNT+"\"}",true).join();
                socket.sendText("{\"type\":\"prompt\",\"voicePrompt\":\"latest case\",\"last\":true}",true).join();
                assertThat(received.poll(5,TimeUnit.SECONDS)).contains("CL-1006","\"type\":\"text\"");
            } finally {socket.sendClose(WebSocket.NORMAL_CLOSURE,"done").join();}
            assertThatThrownBy(() -> client.newWebSocketBuilder().header("X-Twilio-Signature",sign(externalUrl,Map.of()))
                    .buildAsync(URI.create("ws://127.0.0.1:"+port+path),new WebSocket.Listener(){}).join())
                    .hasCauseInstanceOf(java.net.http.WebSocketHandshakeException.class);
        }
    }
    @Test void unsignedHttpAndWebsocketRequestsAreRejected() throws Exception {
        try(var client=HttpClient.newHttpClient()) {
            assertThat(webhook(client,"/twilio/voice",Map.of("AccountSid",ACCOUNT,"To","+15005550006"),"invalid").statusCode()).isEqualTo(403);
            assertThatThrownBy(() -> client.newWebSocketBuilder().buildAsync(URI.create("ws://127.0.0.1:"+port+"/twilio/relay/unknown"),new WebSocket.Listener(){}).join())
                    .hasCauseInstanceOf(java.net.http.WebSocketHandshakeException.class);
        }
    }
}
