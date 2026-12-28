package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.ConversationReply;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketMessage;
import org.springframework.web.socket.WebSocketSession;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class VoiceSocketHandlerTest {
    final ConversationService conversations=mock(ConversationService.class);
    final Clock clock=mock(Clock.class);
    final String sid="CA"+"0".repeat(32);
    final String account="AC"+"0".repeat(32);
    final VoiceSocketHandler handler=new VoiceSocketHandler(conversations,
            new TwilioRequestService(new IntegrationProperties("https://voice.caseline-demo.org",
                    new IntegrationProperties.Twilio(account,"1".repeat(32),"+15005550006"),null)),clock);
    WebSocketSession socket() throws Exception {
        var socket=mock(WebSocketSession.class); when(socket.getId()).thenReturn("socket"); when(socket.isOpen()).thenReturn(true);
        when(socket.getAttributes()).thenReturn(Map.of("grant",new VoiceAccessService.Grant("operator",true,sid, Instant.MAX)));
        handler.afterConnectionEstablished(socket); return socket;
    }
    void setup(WebSocketSession socket) throws Exception {
        when(conversations.create("operator",true,"TWILIO")).thenReturn("conversation");
        handler.handleMessage(socket,new TextMessage("{\"type\":\"setup\",\"callSid\":\""+sid+"\",\"accountSid\":\""+account+"\"}"));
    }
    @AfterEach void stop() { handler.stop(); }
    @Test void finalPromptProducesTwilioTextMessageButPartialPromptDoesNot() throws Exception {
        var socket=socket(); setup(socket);
        when(conversations.voiceTurn("conversation","operator","latest case")).thenReturn(new ConversationReply("conversation","CL-1006 evidence.","LIVE_AI",List.of(),"CL-1006",false));
        handler.handleMessage(socket,new TextMessage("{\"type\":\"prompt\",\"last\":false,\"voicePrompt\":\"latest\"}"));
        verify(conversations,never()).voiceTurn(anyString(),anyString(),anyString());
        handler.handleMessage(socket,new TextMessage("{\"type\":\"prompt\",\"last\":true,\"voicePrompt\":\"latest case\"}"));
        var message=ArgumentCaptor.forClass(WebSocketMessage.class);
        verify(socket,timeout(3000)).sendMessage(message.capture());
        assertThat(message.getValue().getPayload().toString()).contains("\"type\":\"text\"","\"last\":true","CL-1006 evidence.");
    }
    @Test void promptBeforeSetupAndWrongCallIdAreRejected() throws Exception {
        var socket=socket();
        handler.handleMessage(socket,new TextMessage("{\"type\":\"prompt\",\"last\":true,\"voicePrompt\":\"latest\"}"));
        verify(socket).close(CloseStatus.POLICY_VIOLATION); verifyNoInteractions(conversations);
        handler.handleMessage(socket,new TextMessage("{\"type\":\"setup\",\"callSid\":\"wrong\",\"accountSid\":\""+account+"\"}"));
        verify(socket,times(2)).close(CloseStatus.POLICY_VIOLATION);
    }
    @Test void interruptSuppressesStaleAnswer() throws Exception {
        var socket=socket(); setup(socket); var started=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(conversations.voiceTurn(anyString(),anyString(),anyString())).thenAnswer(call -> {
            started.countDown(); release.await(3,TimeUnit.SECONDS);
            return new ConversationReply("conversation","stale","LIVE_AI",List.of(),null,false);
        });
        handler.handleMessage(socket,new TextMessage("{\"type\":\"prompt\",\"last\":true,\"voicePrompt\":\"latest case\"}"));
        assertThat(started.await(3,TimeUnit.SECONDS)).isTrue();
        handler.handleMessage(socket,new TextMessage("{\"type\":\"interrupt\"}")); release.countDown();
        verify(socket,after(200).never()).sendMessage(any());
    }
    @Test void idleSetupAndMaximumCallTimeAreBounded() throws Exception {
        var socket=socket(); when(clock.millis()).thenReturn(16_000L); handler.expire(); verify(socket).close(CloseStatus.NORMAL);
    }
}
