package ai.caseline.services;

import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.json.JsonMapper;

@Component
public class VoiceSocketHandler extends TextWebSocketHandler {
    private static class Call {
        final WebSocketSession socket;
        final VoiceAccessService.Grant grant;
        final long started;
        final AtomicInteger generation = new AtomicInteger();
        String conversation;
        Future<?> pending;
        Call(WebSocketSession session, long started) {
            socket = new ConcurrentWebSocketSessionDecorator(session, 5000, 16_384);
            grant = (VoiceAccessService.Grant) session.getAttributes().get("grant"); this.started = started;
        }
        void cancel() { generation.incrementAndGet(); if (pending != null) pending.cancel(true); }
    }
    private final ConcurrentHashMap<String,Call> calls = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();
    private final ConversationService conversations;
    private final TwilioRequestService signatures;
    private final Clock clock;
    private final JsonMapper json = new JsonMapper();
    public VoiceSocketHandler(ConversationService conversations, TwilioRequestService signatures, Clock clock) {
        this.conversations = conversations; this.signatures = signatures; this.clock = clock;
    }
    @Override public synchronized void afterConnectionEstablished(WebSocketSession session) throws Exception {
        if (calls.size() >= 4 || session.getAttributes().get("grant") == null) { session.close(CloseStatus.POLICY_VIOLATION); return; }
        session.setTextMessageSizeLimit(8192);
        calls.put(session.getId(), new Call(session, clock.millis()));
    }
    @Override protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        var call = calls.get(session.getId()); if (call == null) return;
        try {
            var event = json.readTree(message.getPayload());
            switch (event.path("type").asString()) {
                case "setup" -> {
                    if (call.conversation != null || !call.grant.callSid().equals(event.path("callSid").asString())
                            || !signatures.matchesAccount(event.path("accountSid").asString())) {
                        session.close(CloseStatus.POLICY_VIOLATION); return;
                    }
                    call.conversation = conversations.create(call.grant.owner(), call.grant.write(), "TWILIO");
                }
                case "interrupt" -> call.cancel();
                case "prompt" -> {
                    if (call.conversation == null) { session.close(CloseStatus.POLICY_VIOLATION); return; }
                    if (!event.path("last").asBoolean()) return;
                    var question = event.path("voicePrompt").asString();
                    if (question.isBlank() || question.length() > 1000) { session.close(CloseStatus.TOO_BIG_TO_PROCESS); return; }
                    call.cancel(); int generation = call.generation.get();
                    call.pending = workers.submit(() -> {
                        try {
                            var reply = conversations.voiceTurn(call.conversation, call.grant.owner(), question);
                            if (generation == call.generation.get() && call.socket.isOpen()) send(call, reply.text());
                        } catch (Exception e) {
                            if (generation == call.generation.get() && call.socket.isOpen()) {
                                try { send(call, "I could not complete that turn. Check the console before retrying any action."); }
                                catch (Exception ignored) { close(call); }
                            }
                        }
                    });
                }
                case "error" -> close(call);
                default -> { }
            }
        } catch (Exception e) { close(call); }
    }
    private void send(Call call, String text) throws Exception {
        // Database-backed replies are sent as a complete turn; no fabricated provider token stream.
        call.socket.sendMessage(new TextMessage(json.writeValueAsString(Map.of("type", "text", "token", text, "last", true, "interruptible", true))));
    }
    private void close(Call call) {
        call.cancel();
        try { call.socket.close(CloseStatus.NORMAL); } catch (Exception ignored) { }
    }
    @Override public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        var call = calls.remove(session.getId()); if (call != null) call.cancel();
    }
    @Override public void handleTransportError(WebSocketSession session, Throwable error) {
        var call = calls.remove(session.getId()); if (call != null) close(call);
    }
    @Scheduled(fixedDelay = 5000)
    public void expire() {
        calls.forEach((id, call) -> {
            if (clock.millis() - call.started > (call.conversation == null ? 15_000 : 480_000)) {
                calls.remove(id); close(call);
            }
        });
    }
    @PreDestroy public void stop() { calls.values().forEach(this::close); workers.shutdownNow(); }
}
