package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.PreflightCheck;
import ai.caseline.enums.PreflightStatus;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@Service
public class ProviderAccessService {
    private final HttpClient client;
    private final JsonMapper mapper = new JsonMapper();

    public ProviderAccessService(HttpClient client) {
        this.client = client;
    }

    public List<PreflightCheck> check(IntegrationProperties properties) {
        var twilio = properties.twilio();
        String base = "https://api.twilio.com/2010-04-01/Accounts/" + twilio.accountSid();
        String authorization = "Basic " + Base64.getEncoder().encodeToString(
                (twilio.accountSid() + ":" + twilio.authToken()).getBytes(StandardCharsets.UTF_8));

        var account = verify("twilio_account_access", request(base + ".json")
                        .header("Authorization", authorization).build(),
                json -> twilio.accountSid().equals(json.path("sid").asString())
                        && "active".equals(json.path("status").asString()),
                "Active Twilio account verified.", "Account is not active or does not match configuration.");

        var number = verify("twilio_voice_number", request(base + "/IncomingPhoneNumbers.json?PhoneNumber="
                        + encode(twilio.phoneNumber()) + "&PageSize=1")
                        .header("Authorization", authorization).build(),
                json -> hasVoiceNumber(json, twilio),
                "Voice-capable number verified on the configured account.",
                "Configured number was not found with voice capability on this account.");

        var ai = properties.ai();
        var modelRequest = switch (ai.provider()) {
            case "openai" -> request("https://api.openai.com/v1/models/" + encode(ai.model()))
                    .header("Authorization", "Bearer " + ai.apiKey()).build();
            case "gemini" -> request("https://generativelanguage.googleapis.com/v1beta/models/" + encode(ai.model()))
                    .header("x-goog-api-key", ai.apiKey()).build();
            case "ollama" -> request(ai.ollamaOrigin().resolve("/api/tags").toString()).build();
            default -> throw new IllegalArgumentException("Unsupported AI provider");
        };
        var model = verify("ai_model_access", modelRequest,
                json -> modelMatches(json, ai),
                "Model metadata is accessible; generation, tool calling and quota are not verified.",
                "Model metadata did not match the configured model or required generation method.");
        return List.of(account, number, model);
    }

    private PreflightCheck verify(String name, HttpRequest request, Predicate<JsonNode> matches,
            String successMessage, String mismatchMessage) {
        if (Thread.currentThread().isInterrupted()) {
            return failed(name, "Check interrupted. Run it again when ready.");
        }
        try {
            var response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                return failed(name, "Provider returned HTTP " + response.statusCode()
                        + ". Check credentials, permissions, model availability and provider status.");
            }
            if (!matches.test(mapper.readTree(response.body()))) {
                return failed(name, mismatchMessage);
            }
            return new PreflightCheck(name, PreflightStatus.PASSED, successMessage);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return failed(name, "Check interrupted. Run it again when ready.");
        } catch (IOException | RuntimeException exception) {
            // Provider bodies and exception messages can contain credentials or account data.
            return failed(name, "Provider request failed or returned invalid data. Check network access and configuration.");
        }
    }

    private static boolean hasVoiceNumber(JsonNode json, IntegrationProperties.Twilio twilio) {
        var numbers = json.path("incoming_phone_numbers");
        if (!numbers.isArray()) {
            return false;
        }
        for (var number : numbers) {
            if (twilio.phoneNumber().equals(number.path("phone_number").asString())
                    && twilio.accountSid().equals(number.path("account_sid").asString())
                    && number.path("capabilities").path("voice").asBoolean(false)) {
                return true;
            }
        }
        return false;
    }

    private static boolean modelMatches(JsonNode json, IntegrationProperties.Ai ai) {
        if ("ollama".equals(ai.provider())) {
            var models = json.path("models");
            if (!models.isArray()) return false;
            for (var model : models) {
                if (ai.model().equals(model.path("name").asString())
                        && model.path("size").asLong() > 0
                        && model.path("remote_host").asString().isEmpty()
                        && model.path("remote_model").asString().isEmpty()) return true;
            }
            return false;
        }
        if ("openai".equals(ai.provider())) {
            return ai.model().equals(json.path("id").asString())
                    && "model".equals(json.path("object").asString());
        }
        if (!("models/" + ai.model()).equals(json.path("name").asString())) {
            return false;
        }
        var methods = json.path("supportedGenerationMethods");
        if (methods.isArray()) {
            for (var method : methods) {
                if ("generateContent".equals(method.asString())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static HttpRequest.Builder request(String uri) {
        return HttpRequest.newBuilder(URI.create(uri))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "application/json")
                .GET();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static PreflightCheck failed(String name, String message) {
        return new PreflightCheck(name, PreflightStatus.FAILED, message);
    }
}
