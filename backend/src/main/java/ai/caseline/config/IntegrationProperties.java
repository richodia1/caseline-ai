package ai.caseline.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("caseline.integrations")
public record IntegrationProperties(String publicBaseUrl, Twilio twilio, Ai ai) {
    public IntegrationProperties {
        publicBaseUrl = clean(publicBaseUrl);
        twilio = twilio == null ? new Twilio(null, null, null) : twilio;
        ai = ai == null ? new Ai(null, null, null) : ai;
    }

    @Override
    public String toString() {
        return "IntegrationProperties[redacted]";
    }

    public record Twilio(String accountSid, String authToken, String phoneNumber) {
        public Twilio {
            accountSid = clean(accountSid);
            authToken = clean(authToken);
            phoneNumber = clean(phoneNumber);
        }

        @Override
        public String toString() {
            return "Twilio[redacted]";
        }
    }

    public record Ai(String provider, String model, String apiKey) {
        public Ai {
            provider = clean(provider);
            model = clean(model);
            apiKey = clean(apiKey);
        }

        @Override
        public String toString() {
            return "Ai[redacted]";
        }
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
