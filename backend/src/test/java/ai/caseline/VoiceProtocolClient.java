package ai.caseline;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import tools.jackson.databind.json.JsonMapper;
import static org.assertj.core.api.Assertions.assertThat;

// Protocol fixtures only: HTTP and WebSocket traffic always goes to this test's loopback server.
final class VoiceProtocolClient implements AutoCloseable {
    static final String ACCOUNT = "AC" + "0".repeat(32);
    static final String NUMBER = "+15005550006";
    static final String ORIGIN = "https://voice.caseline-demo.org";
    private final int port;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    private final JsonMapper json = new JsonMapper();

    VoiceProtocolClient(int port) { this.port = port; }

    static String sign(String url, Map<String, String> form) throws Exception {
        var payload = new StringBuilder(url);
        new java.util.TreeMap<>(form).forEach((key, value) -> payload.append(key).append(value));
        var mac = javax.crypto.Mac.getInstance("HmacSHA1");
        mac.init(new javax.crypto.spec.SecretKeySpec("1".repeat(32).getBytes(StandardCharsets.UTF_8), "HmacSHA1"));
        return java.util.Base64.getEncoder().encodeToString(mac.doFinal(payload.toString().getBytes(StandardCharsets.UTF_8)));
    }

    HttpResponse<String> webhook(String path, Map<String, String> form, String signature) throws Exception {
        var body = form.entrySet().stream().map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
                + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8)).collect(Collectors.joining("&"));
        return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(5)).header("X-Twilio-Signature", signature)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    String exchange(String callSid, String code) throws Exception {
        var form = Map.of("AccountSid", ACCOUNT, "CallSid", callSid, "To", NUMBER);
        var incoming = webhook("/twilio/voice", form, sign(ORIGIN + "/twilio/voice", form));
        assertThat(incoming.statusCode()).isEqualTo(200);
        assertThat(incoming.body()).contains("Gather", "numDigits=\"8\"");
        var exchange = Map.of("AccountSid", ACCOUNT, "CallSid", callSid, "To", NUMBER, "Digits", code);
        var response = webhook("/twilio/voice/access", exchange, sign(ORIGIN + "/twilio/voice/access", exchange));
        assertThat(response.statusCode()).isEqualTo(200);
        var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var document = factory.newDocumentBuilder().parse(new ByteArrayInputStream(response.body().getBytes(StandardCharsets.UTF_8)));
        var relay = (org.w3c.dom.Element) document.getElementsByTagName("ConversationRelay").item(0);
        assertThat(relay).isNotNull();
        var external = relay.getAttribute("url");
        assertThat(external).startsWith("wss://voice.caseline-demo.org/twilio/relay/");
        return external;
    }

    Relay connect(String externalUrl, String callSid) throws Exception {
        var relay = new Relay();
        var path = URI.create(externalUrl).getPath();
        relay.socket = client.newWebSocketBuilder().header("X-Twilio-Signature", sign(externalUrl, Map.of()))
                .buildAsync(URI.create("ws://127.0.0.1:" + port + path), relay).get(5, TimeUnit.SECONDS);
        relay.socket.sendText(json.writeValueAsString(Map.of("type", "setup", "callSid", callSid,
                "accountSid", ACCOUNT)), true).get(5, TimeUnit.SECONDS);
        return relay;
    }

    void connectUnsigned() throws Exception {
        var socket = client.newWebSocketBuilder().buildAsync(URI.create("ws://127.0.0.1:" + port + "/twilio/relay/unknown"),
                new WebSocket.Listener() {}).get(5, TimeUnit.SECONDS);
        socket.abort();
    }

    final class Relay implements WebSocket.Listener, AutoCloseable {
        private WebSocket socket;
        private final LinkedBlockingQueue<String> received = new LinkedBlockingQueue<>();
        private final StringBuilder parts = new StringBuilder();
        private int waitingNotices;
        private double waitingSeconds;
        int waitingNotices() { return waitingNotices; }
        double waitingSeconds() { return waitingSeconds; }
        @Override public void onOpen(WebSocket ws) { ws.request(1); }
        @Override public CompletionStage<?> onText(WebSocket ws, CharSequence text, boolean last) {
            parts.append(text);
            if (last) { received.add(parts.toString()); parts.setLength(0); }
            ws.request(1);
            return null;
        }
        String turn(String question, int timeoutSeconds) throws Exception {
            waitingNotices = 0; waitingSeconds = 0;
            long started = System.nanoTime();
            long deadline = started + TimeUnit.SECONDS.toNanos(timeoutSeconds);
            socket.sendText(json.writeValueAsString(Map.of("type", "prompt", "voicePrompt", question, "last", true)), true)
                    .get(5, TimeUnit.SECONDS);
            while (true) {
                var message = received.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                assertThat(message).as("Expected a voice protocol reply").isNotNull();
                var reply = json.readTree(message);
                assertThat(reply.path("type").asString()).isEqualTo("text");
                assertThat(reply.path("interruptible").asBoolean()).isTrue();
                if (reply.path("last").asBoolean()) return reply.path("token").asString();
                assertThat(waitingNotices++).as("At most one waiting notice per turn").isZero();
                assertThat(reply.path("token").asString()).isEqualTo("One moment while I check that request. ");
                waitingSeconds = (System.nanoTime() - started) / 1_000_000_000d;
            }
        }
        @Override public void close() {
            try { socket.sendClose(WebSocket.NORMAL_CLOSURE, "test complete").get(5, TimeUnit.SECONDS); }
            catch (Exception ignored) { socket.abort(); }
        }
    }

    @Override public void close() { client.close(); }
}
