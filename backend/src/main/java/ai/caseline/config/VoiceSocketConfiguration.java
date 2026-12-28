package ai.caseline.config;

import ai.caseline.services.TwilioRequestService;
import ai.caseline.services.VoiceAccessService;
import ai.caseline.services.VoiceSocketHandler;
import java.util.Map;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.HandshakeInterceptor;

@Configuration
@EnableWebSocket
public class VoiceSocketConfiguration implements WebSocketConfigurer {
    private final VoiceSocketHandler handler;
    private final VoiceAccessService access;
    private final TwilioRequestService signatures;
    public VoiceSocketConfiguration(VoiceSocketHandler handler, VoiceAccessService access, TwilioRequestService signatures) {
        this.handler = handler; this.access = access; this.signatures = signatures;
    }
    @Override public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/twilio/relay/{ticket}").setAllowedOrigins("*").addInterceptors(new HandshakeInterceptor() {
            @Override public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response, WebSocketHandler ignored, Map<String,Object> attributes) {
                String path = request.getURI().getRawPath();
                if (!access.enabled() || request.getURI().getRawQuery() != null
                        || !signatures.validate(path, Map.of(), request.getHeaders().getFirst("X-Twilio-Signature"), true)) {
                    response.setStatusCode(HttpStatus.FORBIDDEN); return false;
                }
                var grant = access.consume(path.substring(path.lastIndexOf('/') + 1));
                if (grant == null) { response.setStatusCode(HttpStatus.FORBIDDEN); return false; }
                attributes.put("grant", grant); return true;
            }
            @Override public void afterHandshake(ServerHttpRequest req, ServerHttpResponse res, WebSocketHandler h, Exception error) { }
        });
    }
}
