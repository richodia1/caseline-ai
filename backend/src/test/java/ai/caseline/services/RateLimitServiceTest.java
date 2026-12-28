package ai.caseline.services;

import java.time.Clock;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class RateLimitServiceTest {
    @Test void limitsPerKeyAndRecoversAfterOneMinute() {
        var clock=mock(Clock.class); var limits=new RateLimitService(clock);
        when(clock.millis()).thenReturn(1000L);
        limits.check("operator",2); limits.check("operator",2);
        assertThatThrownBy(() -> limits.check("operator",2)).isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        assertThatCode(() -> limits.check("viewer",2)).doesNotThrowAnyException();
        when(clock.millis()).thenReturn(61000L);
        assertThatCode(() -> limits.check("operator",2)).doesNotThrowAnyException();
    }
}
