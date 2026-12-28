package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.PreflightReport;
import com.twilio.security.RequestValidator;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class VoiceAccessServiceTest {
    final Clock clock=mock(Clock.class);
    final IntegrationProperties properties=new IntegrationProperties("https://voice.caseline-demo.org",
            new IntegrationProperties.Twilio("AC"+"0".repeat(32),"1".repeat(32),"+15005550006"),null);
    VoiceAccessService service() {
        when(clock.instant()).thenReturn(Instant.parse("2026-12-28T12:00:00Z"));
        var preflight=mock(ProviderPreflightService.class);
        when(preflight.check(false)).thenReturn(new PreflightReport(true,false,false,false,List.of(),List.of()));
        return new VoiceAccessService(clock,properties,new RateLimitService(clock),preflight,true,true,true);
    }
    @Test void codeAndCallBoundTicketAreSingleUse() {
        var service=service(); var code=service.issue("viewer",false); var sid="CA"+"0".repeat(32);
        assertThat(code.code()).matches("[0-9]{8}");
        var ticket=service.exchange(code.code(),sid); assertThat(ticket).isNotNull();
        assertThat(service.exchange(code.code(),sid)).isNull();
        var grant=service.consume(ticket); assertThat(grant.owner()).isEqualTo("viewer"); assertThat(grant.write()).isFalse(); assertThat(grant.callSid()).isEqualTo(sid);
        assertThat(service.consume(ticket)).isNull();
    }
    @Test void expiredAndSupersededCodesAreRejected() {
        var service=service(); var old=service.issue("operator",true); var current=service.issue("operator",true);
        assertThat(service.exchange(old.code(),"CA"+"0".repeat(32))).isNull();
        when(clock.instant()).thenReturn(Instant.parse("2026-12-28T12:06:00Z"));
        assertThat(service.exchange(current.code(),"CA"+"0".repeat(32))).isNull();
    }
    @Test void enablingVoiceWithoutLiveAiFailsStartup() {
        assertThatThrownBy(() -> new VoiceAccessService(clock,properties,new RateLimitService(clock),mock(ProviderPreflightService.class),true,false,true)).isInstanceOf(IllegalStateException.class);
    }
    @Test void sdkValidatesExactExternalUrlsAndRejectsTampering() {
        var service=new TwilioRequestService(properties);
        var form=Map.of("CallSid","CA"+"0".repeat(32),"Digits","12345678");
        String signature=sign("https://voice.caseline-demo.org/twilio/voice/access",form);
        assertThat(service.validate("/twilio/voice/access",form,signature,false)).isTrue();
        assertThat(service.validate("/twilio/voice/access",Map.of("Digits","11111111"),signature,false)).isFalse();
        String socketSignature=sign("wss://voice.caseline-demo.org/twilio/relay/ticket",Map.of());
        assertThat(service.validate("/twilio/relay/ticket",Map.of(),socketSignature,true)).isTrue();
        assertThat(service.validate("/twilio/relay/ticket",Map.of(),null,true)).isFalse();
    }
    private String sign(String url, Map<String,String> form) {
        try {
            var payload=new StringBuilder(url);
            new java.util.TreeMap<>(form).forEach((key,value) -> payload.append(key).append(value));
            var mac=javax.crypto.Mac.getInstance("HmacSHA1");
            mac.init(new javax.crypto.spec.SecretKeySpec(properties.twilio().authToken().getBytes(java.nio.charset.StandardCharsets.UTF_8),"HmacSHA1"));
            return java.util.Base64.getEncoder().encodeToString(mac.doFinal(payload.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch(Exception e) { throw new AssertionError(e); }
    }
}
