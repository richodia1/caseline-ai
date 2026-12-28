package ai.caseline.config;

import java.net.URI;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("caseline.integrations")
public record IntegrationProperties(String publicBaseUrl, Twilio twilio, Ai ai) {
    public IntegrationProperties {
        publicBaseUrl = clean(publicBaseUrl);
        twilio = twilio == null ? new Twilio(null, null, null) : twilio;
        ai = ai == null ? new Ai(null, null, null, null) : ai;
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

    public record Ai(String provider, String model, String apiKey, String ollamaBaseUrl) {
        public Ai {
            provider = clean(provider);
            model = clean(model);
            apiKey = clean(apiKey);
            ollamaBaseUrl = clean(ollamaBaseUrl);
            if (ollamaBaseUrl.isEmpty()) ollamaBaseUrl = "http://127.0.0.1:11434";
        }

        public boolean validOllamaOrigin() {
            return List.of("http://127.0.0.1:11434", "http://localhost:11434",
                    "http://host.docker.internal:11434", "http://ollama:11434").contains(ollamaBaseUrl);
        }

        public URI ollamaOrigin() {
            if (!validOllamaOrigin()) throw new IllegalArgumentException("Use a supported local Ollama origin");
            return URI.create(ollamaBaseUrl);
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
