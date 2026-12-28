package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.PreflightCheck;
import ai.caseline.dto.PreflightReport;
import ai.caseline.enums.PreflightStatus;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;

@Service
public class ProviderPreflightService {
    private final IntegrationProperties properties;
    private final ProviderAccessService accessService;

    public ProviderPreflightService(IntegrationProperties properties, ProviderAccessService accessService) {
        this.properties = properties;
        this.accessService = accessService;
    }

    public PreflightReport check(boolean remoteChecksRequested) {
        return check(remoteChecksRequested, List.of());
    }

    public PreflightReport check(boolean remoteChecksRequested, List<PreflightCheck> prerequisites) {
        var checks = new ArrayList<>(prerequisites);
        add(checks, "CASELINE_PUBLIC_BASE_URL", isPublicHttpsOrigin(properties.publicBaseUrl()),
                "Set a public HTTPS hostname origin, without credentials, path, query or fragment.");
        add(checks, "TWILIO_ACCOUNT_SID", properties.twilio().accountSid().matches("AC[0-9a-fA-F]{32}"),
                "Set the account SID from the Twilio Console (AC followed by 32 hexadecimal characters).");
        add(checks, "TWILIO_AUTH_TOKEN", properties.twilio().authToken().matches("[0-9a-fA-F]{32}"),
                "Set the account's Auth Token from the Twilio Console, not an API key SID or test credential.");
        add(checks, "TWILIO_PHONE_NUMBER", properties.twilio().phoneNumber().matches("\\+[1-9][0-9]{7,14}"),
                "Set the Twilio number in international E.164 format, including the plus sign.");
        boolean local = "ollama".equals(properties.ai().provider());
        add(checks, "AI_PROVIDER", List.of("openai", "gemini", "ollama").contains(properties.ai().provider()),
                "Set AI_PROVIDER to openai, gemini or ollama.");
        add(checks, "AI_MODEL", properties.ai().model().matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}"),
                "Set an available text model ID for your provider, without a URL or models/ prefix.");
        if (local) {
            add(checks, "OLLAMA_BASE_URL", properties.ai().validOllamaOrigin(),
                    "Use http://127.0.0.1:11434, http://localhost:11434, http://host.docker.internal:11434 or http://ollama:11434.");
            add(checks, "ollama_local_model", !properties.ai().model().endsWith("cloud"),
                    "Use an installed local model, not a cloud model.");
        } else {
            add(checks, "AI_API_KEY", properties.ai().apiKey().matches("[\\x21-\\x7E]{8,512}")
                        && !properties.ai().apiKey().contains("\"") && !properties.ai().apiKey().contains("'"),
                "Set the provider API key without quotes, whitespace or line breaks.");
        }
        boolean valid = checks.stream().allMatch(check -> check.status() == PreflightStatus.PASSED);
        boolean verified = false;
        if (valid && remoteChecksRequested) {
            var remote = accessService.check(properties);
            checks.addAll(remote);
            verified = remote.stream().allMatch(check -> check.status() == PreflightStatus.PASSED);
        } else {
            String message = valid ? "Run --preflight --check-providers to perform read-only provider requests."
                    : "Fix configuration before making provider requests.";
            for (String name : List.of("twilio_account_access", "twilio_voice_number", "ai_model_access")) {
                checks.add(new PreflightCheck(name, PreflightStatus.NOT_RUN, message));
            }
        }
        return new PreflightReport(valid, remoteChecksRequested, verified, false, checks, List.of(
                "Confirm ConversationRelay onboarding and access in the Twilio Console.",
                "Deploy and verify public HTTPS/WSS connectivity; URL syntax alone does not prove reachability.",
                "Verify model structured intent generation with an agreed usage budget; metadata access is not inference verification.",
                "Complete a real two-way telephone call using a console access code; configured endpoints are not proof of a working call."));
    }

    private static void add(List<PreflightCheck> checks, String name, boolean valid, String error) {
        checks.add(new PreflightCheck(name, valid ? PreflightStatus.PASSED : PreflightStatus.FAILED,
                valid ? "Configuration format accepted; not proof of service access." : error));
    }

    private static boolean isPublicHttpsOrigin(String value) {
        try {
            var uri = URI.create(value);
            String host = uri.getHost();
            if (!"https".equals(uri.getScheme()) || host == null || uri.getUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null
                    || !(uri.getRawPath().isEmpty() || "/".equals(uri.getRawPath()))
                    || !(uri.getPort() == -1 || uri.getPort() == 443)) {
                return false;
            }
            host = host.toLowerCase(Locale.ROOT);
            if (!host.contains(".") || host.endsWith(".") || host.matches("[0-9.]+") || host.contains(":")) {
                return false;
            }
            for (String reserved : List.of("localhost", "local", "internal", "test", "invalid", "example",
                    "example.com", "example.org", "example.net")) {
                if (host.equals(reserved) || host.endsWith("." + reserved)) {
                    return false;
                }
            }
            return true;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }
}
