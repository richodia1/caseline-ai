package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.ConversationReply;
import java.io.IOException;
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
import tools.jackson.databind.json.JsonMapper;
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
    final JsonMapper json=new JsonMapper();
    WebSocketSession socket() throws Exception { return socket("socket"); }
    WebSocketSession socket(String id) throws Exception {
        var socket=mock(WebSocketSession.class); when(socket.getId()).thenReturn(id); when(socket.isOpen()).thenReturn(true);
        when(socket.getAttributes()).thenReturn(Map.of("grant",new VoiceAccessService.Grant("operator",true,sid, Instant.MAX)));
        handler.afterConnectionEstablished(socket); return socket;
    }
    void setup(WebSocketSession socket) throws Exception {
        when(conversations.create("operator",true,"TWILIO")).thenReturn("conversation");
        handler.handleMessage(socket,new TextMessage("{\"type\":\"setup\",\"callSid\":\""+sid+"\",\"accountSid\":\""+account+"\"}"));
    }
    void prompt(WebSocketSession socket,String question) throws Exception {
        handler.handleMessage(socket,new TextMessage(json.writeValueAsString(Map.of("type","prompt","last",true,"voicePrompt",question))));
    }
    ConversationReply reply(String text) { return new ConversationReply("conversation",text,"LIVE_AI",List.of(),null,false); }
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
        when(clock.millis()).thenReturn(5000L); handler.expire();
        verify(socket,times(1)).sendMessage(any());
    }
    @Test void promptBeforeSetupAndWrongCallIdAreRejected() throws Exception {
        var socket=socket();
        handler.handleMessage(socket,new TextMessage("{\"type\":\"prompt\",\"last\":true,\"voicePrompt\":\"latest\"}"));
        verify(socket).close(CloseStatus.POLICY_VIOLATION); verifyNoInteractions(conversations);
        handler.handleMessage(socket,new TextMessage("{\"type\":\"setup\",\"callSid\":\"wrong\",\"accountSid\":\""+account+"\"}"));
        verify(socket,times(1)).close(CloseStatus.POLICY_VIOLATION);
        var wrong=socket("wrong-call");
        handler.handleMessage(wrong,new TextMessage("{\"type\":\"setup\",\"callSid\":\"wrong\",\"accountSid\":\""+account+"\"}"));
        verify(wrong).close(CloseStatus.POLICY_VIOLATION); verifyNoInteractions(conversations);
    }
    @Test void interruptSuppressesStaleAnswer() throws Exception {
        var socket=socket(); setup(socket); var started=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(conversations.voiceTurn(anyString(),anyString(),anyString())).thenAnswer(call -> {
            started.countDown(); release.await(3,TimeUnit.SECONDS);
            return new ConversationReply("conversation","stale","LIVE_AI",List.of(),null,false);
        });
        handler.handleMessage(socket,new TextMessage("{\"type\":\"prompt\",\"last\":true,\"voicePrompt\":\"latest case\"}"));
        assertThat(started.await(3,TimeUnit.SECONDS)).isTrue();
        handler.handleMessage(socket,new TextMessage("{\"type\":\"interrupt\"}"));
        when(clock.millis()).thenReturn(3000L); handler.expire(); release.countDown();
        verify(socket,after(200).never()).sendMessage(any());
    }
    @Test void idleSetupAndMaximumCallTimeAreBounded() throws Exception {
        var socket=socket(); when(clock.millis()).thenReturn(16_000L); handler.expire(); verify(socket).close(CloseStatus.NORMAL);
    }
    @Test void slowTurnGetsOneNonFinalWaitingNoticeThenItsFinalAnswer() throws Exception {
        var socket=socket(); setup(socket); var started=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(conversations.voiceTurn(anyString(),anyString(),anyString())).thenAnswer(call -> {
            started.countDown(); release.await(3,TimeUnit.SECONDS); return reply("Recorded evidence.");
        });
        try {
            prompt(socket,"latest case"); assertThat(started.await(3,TimeUnit.SECONDS)).isTrue();
            when(clock.millis()).thenReturn(1999L); handler.expire(); verify(socket,never()).sendMessage(any());
            when(clock.millis()).thenReturn(2000L); handler.expire(); handler.expire();
            var messages=ArgumentCaptor.forClass(WebSocketMessage.class);
            verify(socket,times(1)).sendMessage(messages.capture());
            var waiting=json.readTree(messages.getValue().getPayload().toString());
            assertThat(waiting.path("token").asString()).isEqualTo("One moment while I check that request. ");
            assertThat(waiting.path("last").asBoolean()).isFalse();
            assertThat(waiting.path("interruptible").asBoolean()).isTrue();
            release.countDown();
            verify(socket,timeout(3000).times(2)).sendMessage(messages.capture());
            var answer=json.readTree(messages.getValue().getPayload().toString());
            assertThat(answer.path("token").asString()).isEqualTo("Recorded evidence.");
            assertThat(answer.path("last").asBoolean()).isTrue();
            when(clock.millis()).thenReturn(5000L); handler.expire(); verify(socket,times(2)).sendMessage(any());
        } finally { release.countDown(); }
    }
    @Test void aNewTurnSuppressesLateOutputEvenWhenTheOldWorkerIgnoresInterruption() throws Exception {
        var socket=socket(); setup(socket); var started=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(conversations.voiceTurn("conversation","operator","old question")).thenAnswer(call -> {
            started.countDown();
            try { release.await(3,TimeUnit.SECONDS); }
            catch(InterruptedException ignored) { release.await(3,TimeUnit.SECONDS); }
            return reply("stale answer");
        });
        when(conversations.voiceTurn("conversation","operator","new question")).thenReturn(reply("fresh answer"));
        try {
            prompt(socket,"old question"); assertThat(started.await(3,TimeUnit.SECONDS)).isTrue();
            when(clock.millis()).thenReturn(2000L); handler.expire();
            handler.handleMessage(socket,new TextMessage("{\"type\":\"interrupt\"}"));
            prompt(socket,"new question");
            verify(socket,timeout(3000).times(2)).sendMessage(any());
            release.countDown();
            var messages=ArgumentCaptor.forClass(WebSocketMessage.class);
            verify(socket,after(200).times(2)).sendMessage(messages.capture());
            assertThat(messages.getAllValues()).allSatisfy(m -> assertThat(m.getPayload().toString()).doesNotContain("stale answer"));
            assertThat(messages.getValue().getPayload().toString()).contains("fresh answer","\"last\":true");
        } finally { release.countDown(); }
    }
    @Test void disconnectSuppressesPendingWaitingNoticeAndAnswer() throws Exception {
        var socket=socket(); setup(socket); var started=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(conversations.voiceTurn(anyString(),anyString(),anyString())).thenAnswer(call -> {
            started.countDown(); release.await(3,TimeUnit.SECONDS); return reply("stale answer");
        });
        try {
            prompt(socket,"latest case"); assertThat(started.await(3,TimeUnit.SECONDS)).isTrue();
            handler.afterConnectionClosed(socket,CloseStatus.NORMAL);
            when(clock.millis()).thenReturn(3000L); handler.expire(); release.countDown();
            verify(socket,after(200).never()).sendMessage(any());
        } finally { release.countDown(); }
    }
    @Test void completedSetupStillExpiresAtTheMaximumCallTime() throws Exception {
        var socket=socket(); setup(socket);
        when(clock.millis()).thenReturn(479_999L); handler.expire(); verify(socket,never()).close(any());
        when(clock.millis()).thenReturn(480_000L); handler.expire(); verify(socket).close(CloseStatus.NORMAL);
        prompt(socket,"late question"); verify(conversations,never()).voiceTurn(anyString(),anyString(),anyString());
    }
    @Test void protocolErrorReleasesCapacityWithoutWaitingForTheCloseCallback() throws Exception {
        var first=socket("first"); socket("second"); socket("third"); socket("fourth");
        var refused=socket("fifth"); verify(refused).close(CloseStatus.POLICY_VIOLATION);
        handler.handleMessage(first,new TextMessage("{\"type\":\"error\"}"));
        verify(first).close(CloseStatus.NORMAL);
        var admitted=socket("sixth"); verify(admitted,never()).close(any());
        setup(admitted); verify(conversations).create("operator",true,"TWILIO");
    }
    @Test void failedWaitingMessageClosesTheCallAndSuppressesLaterOutput() throws Exception {
        var socket=socket(); setup(socket); var started=new CountDownLatch(1); var release=new CountDownLatch(1);
        when(conversations.voiceTurn(anyString(),anyString(),anyString())).thenAnswer(call -> {
            started.countDown(); release.await(3,TimeUnit.SECONDS); return reply("stale answer");
        });
        doThrow(new IOException("fixture send failure")).when(socket).sendMessage(any());
        try {
            prompt(socket,"latest case"); assertThat(started.await(3,TimeUnit.SECONDS)).isTrue();
            when(clock.millis()).thenReturn(2000L); handler.expire();
            verify(socket).close(CloseStatus.NORMAL); release.countDown();
            verify(socket,after(200).times(1)).sendMessage(any());
        } finally { release.countDown(); }
    }
}
