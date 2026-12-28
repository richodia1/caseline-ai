package ai.caseline.services;

import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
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
    private static final String WAITING_MESSAGE = "One moment while I check that request. ";
    private static class Call {
        final WebSocketSession socket;
        final VoiceAccessService.Grant grant;
        final long started;
        int generation;
        String conversation;
        Future<?> pending;
        long turnStarted;
        boolean answering;
        boolean waitingSent;
        boolean closed;
        Call(WebSocketSession session, long started) {
            socket = new ConcurrentWebSocketSessionDecorator(session, 5000, 16_384);
            grant = (VoiceAccessService.Grant) session.getAttributes().get("grant"); this.started = started;
        }
        void cancel() {
            generation++;
            answering = false;
            waitingSent = false;
            if (pending != null) pending.cancel(true);
            pending = null;
        }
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
        synchronized (call) {
            if (call.closed) return;
            try {
                var event = json.readTree(message.getPayload());
                switch (event.path("type").asString()) {
                    case "setup" -> {
                        if (call.conversation != null || !call.grant.callSid().equals(event.path("callSid").asString())
                                || !signatures.matchesAccount(event.path("accountSid").asString())) {
                            close(call, CloseStatus.POLICY_VIOLATION); return;
                        }
                        call.conversation = conversations.create(call.grant.owner(), call.grant.write(), "TWILIO");
                    }
                    case "interrupt" -> call.cancel();
                    case "prompt" -> {
                        if (call.conversation == null) { close(call, CloseStatus.POLICY_VIOLATION); return; }
                        if (!event.path("last").asBoolean()) return;
                        var question = event.path("voicePrompt").asString();
                        if (question.isBlank() || question.length() > 1000) { close(call, CloseStatus.TOO_BIG_TO_PROCESS); return; }
                        call.cancel(); int generation = call.generation;
                        call.turnStarted = clock.millis(); call.answering = true;
                        var conversation = call.conversation;
                        call.pending = workers.submit(() -> answer(call, generation, conversation, question));
                    }
                    case "error" -> close(call);
                    default -> { }
                }
            } catch (Exception e) { close(call); }
        }
    }
    private void answer(Call call, int generation, String conversation, String question) {
        String text;
        try { text = conversations.voiceTurn(conversation, call.grant.owner(), question).text(); }
        catch (Exception e) { text = "I could not complete that turn. Check the console before retrying any action."; }
        // Serialise generation checks and sends with interruption/disconnection, not the slow model call.
        synchronized (call) {
            if (call.closed || generation != call.generation) return;
            call.answering = false; call.pending = null;
            if (!call.socket.isOpen()) { close(call); return; }
            try { send(call, text, true); }
            catch (Exception e) { close(call); }
        }
    }
    private void send(Call call, String text, boolean last) throws Exception {
        call.socket.sendMessage(new TextMessage(json.writeValueAsString(Map.of("type", "text", "token", text, "last", last, "interruptible", true))));
    }
    private void close(Call call) {
        close(call, CloseStatus.NORMAL);
    }
    private void close(Call call, CloseStatus status) {
        synchronized (call) {
            if (call.closed) return;
            call.closed = true; call.cancel();
            calls.remove(call.socket.getId(), call);
            try { call.socket.close(status); } catch (Exception ignored) { }
        }
    }
    @Override public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        var call = calls.remove(session.getId());
        if (call != null) synchronized (call) { call.closed = true; call.cancel(); }
    }
    @Override public void handleTransportError(WebSocketSession session, Throwable error) {
        var call = calls.remove(session.getId()); if (call != null) close(call);
    }
    @Scheduled(fixedDelay = 500)
    public void expire() {
        calls.forEach((id, call) -> {
            synchronized (call) {
                if (call.closed) return;
                long now = clock.millis();
                if (now - call.started >= (call.conversation == null ? 15_000 : 480_000)) {
                    close(call);
                } else if (call.answering && !call.waitingSent && now - call.turnStarted >= 2000) {
                    call.waitingSent = true;
                    try { send(call, WAITING_MESSAGE, false); }
                    catch (Exception e) { close(call); }
                }
            }
        });
    }
    @PreDestroy public void stop() { calls.values().forEach(this::close); workers.shutdownNow(); }
}
