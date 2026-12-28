package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class VoiceAccessService {
    public record Grant(String owner, boolean write, String callSid, Instant expires) { }
    public record AccessCode(String code, Instant expiresAt, String phoneNumber) { }
    private final Map<String,Grant> codes = new HashMap<>();
    private final Map<String,Grant> tickets = new HashMap<>();
    private final Map<String,Instant> admittedCalls = new HashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Clock clock;
    private final IntegrationProperties properties;
    private final RateLimitService limits;
    private final boolean enabled;

    public VoiceAccessService(Clock clock, IntegrationProperties properties, RateLimitService limits,
                              ProviderPreflightService preflight, @Value("${caseline.voice-enabled}") boolean enabled,
                              @Value("${caseline.ai-live}") boolean live, @Value("${server.servlet.session.cookie.secure}") boolean secure) {
        this.clock = clock; this.properties = properties; this.limits = limits; this.enabled = enabled;
        if (enabled && (!live || !secure || !preflight.check(false).configurationValid())) {
            throw new IllegalStateException("Voice requires valid provider configuration, live AI and secure session cookies.");
        }
    }
    public boolean enabled() { return enabled; }
    public synchronized AccessCode issue(String owner, boolean write) {
        requireEnabled(); purge(); limits.check("code:" + owner, 5);
        codes.entrySet().removeIf(e -> e.getValue().owner.equals(owner));
        if (codes.size() >= 100) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        String code;
        do { code = String.format("%08d", random.nextInt(100_000_000)); } while (codes.containsKey(code));
        var expires = clock.instant().plusSeconds(300);
        codes.put(code, new Grant(owner, write, "", expires));
        return new AccessCode(code, expires, properties.twilio().phoneNumber());
    }
    public synchronized String exchange(String code, String callSid) {
        requireEnabled(); purge(); limits.check("voice-access-global", 20);
        if (!callSid.matches("CA[0-9a-fA-F]{32}") || admittedCalls.containsKey(callSid)) return null;
        var grant = codes.remove(code);
        if (grant == null || !grant.expires.isAfter(clock.instant()) || tickets.size() >= 100) return null;
        String ticket = UUID.randomUUID().toString();
        tickets.put(ticket, new Grant(grant.owner, grant.write, callSid, clock.instant().plusSeconds(90)));
        admittedCalls.put(callSid, clock.instant().plusSeconds(3600));
        return ticket;
    }
    public synchronized Grant consume(String ticket) {
        purge(); var grant = tickets.remove(ticket);
        return grant != null && grant.expires.isAfter(clock.instant()) ? grant : null;
    }
    private void purge() {
        codes.entrySet().removeIf(e -> !e.getValue().expires.isAfter(clock.instant()));
        tickets.entrySet().removeIf(e -> !e.getValue().expires.isAfter(clock.instant()));
        admittedCalls.entrySet().removeIf(e -> !e.getValue().isAfter(clock.instant()));
    }
    private void requireEnabled() { if (!enabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Live voice is not enabled."); }
}
