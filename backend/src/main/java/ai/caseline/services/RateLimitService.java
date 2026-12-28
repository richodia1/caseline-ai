package ai.caseline.services;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RateLimitService {
    private record Window(long start, int count) { }
    private final Map<String, Window> windows = new HashMap<>();
    private final Clock clock;
    public RateLimitService(Clock clock) { this.clock = clock; }
    public synchronized void check(String key, int maximum) {
        long now = clock.millis();
        windows.entrySet().removeIf(e -> now - e.getValue().start >= 60_000);
        var window = windows.getOrDefault(key, new Window(now, 0));
        if (window.count >= maximum || windows.size() >= 2000) throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
        windows.put(key, new Window(window.start, window.count + 1));
    }
}
