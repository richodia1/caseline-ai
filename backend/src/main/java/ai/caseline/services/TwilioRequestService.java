package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import com.twilio.security.RequestValidator;
import java.util.Map;
import org.springframework.stereotype.Service;

@Service
public class TwilioRequestService {
    private final IntegrationProperties properties;
    public TwilioRequestService(IntegrationProperties properties) { this.properties = properties; }
    public String origin() { return properties.publicBaseUrl().replaceAll("/$", ""); }
    public String socketUrl(String path) { return origin().replaceFirst("^https://", "wss://") + path; }
    public boolean validate(String path, Map<String,String> parameters, String signature, boolean socket) {
        if (signature == null || properties.twilio().authToken().isBlank()) return false;
        return new RequestValidator(properties.twilio().authToken()).validate(
                socket ? socketUrl(path) : origin() + path, parameters, signature);
    }
    public boolean matchesAccount(String account) { return properties.twilio().accountSid().equals(account); }
    public boolean matchesNumber(String number) { return properties.twilio().phoneNumber().equals(number); }
}
