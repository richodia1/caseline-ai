package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.PreflightCheck;
import ai.caseline.enums.PreflightStatus;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

@Service
public class DeploymentPreflightService {
    private final Environment environment;
    private final IntegrationProperties integrations;

    public DeploymentPreflightService(Environment environment, IntegrationProperties integrations) {
        this.environment = environment;
        this.integrations = integrations;
    }

    public List<PreflightCheck> check() {
        var checks = new ArrayList<PreflightCheck>();
        String domain = value("caseline.domain");
        add(checks, "CASELINE_DOMAIN", matchesPublicOrigin(domain),
                "Set a bare public hostname matching CASELINE_PUBLIC_BASE_URL, without scheme, port or path.");
        add(checks, "SESSION_COOKIE_SECURE", enabled("server.servlet.session.cookie.secure"),
                "Enable secure session cookies for the HTTPS deployment.");
        String operator = value("caseline.operator-password");
        String viewer = value("caseline.viewer-password");
        String database = value("spring.datasource.password");
        add(checks, "CASELINE_OPERATOR_PASSWORD", consolePasswordAccepted(operator),
                "Use a generated operator password of at least 16 characters, at most 72 UTF-8 bytes, without change-me.");
        add(checks, "CASELINE_VIEWER_PASSWORD", consolePasswordAccepted(viewer),
                "Use a generated viewer password of at least 16 characters, at most 72 UTF-8 bytes, without change-me.");
        add(checks, "DATABASE_PASSWORD", passwordAccepted(database)
                        && !database.equals("local-database-only"),
                "Use a generated database password of at least 16 characters, not the local rehearsal default.");
        add(checks, "distinct_passwords", !operator.equals(viewer) && !operator.equals(database)
                        && !viewer.equals(database),
                "Use different passwords for operator, viewer and database access.");
        add(checks, "DATABASE_URL", value("spring.datasource.url").startsWith("jdbc:postgresql://"),
                "Configure a PostgreSQL JDBC URL for persistent server storage; the default H2 file is local-only.");
        add(checks, "DATABASE_USER", !value("spring.datasource.username").isBlank(),
                "Configure the PostgreSQL user; this check does not connect to the database.");
        add(checks, "CASELINE_AI_LIVE", enabled("caseline.ai-live"),
                "Enable live AI before testing the deployed voice demo; rehearsal is not AI inference.");
        add(checks, "CASELINE_VOICE_ENABLED", enabled("caseline.voice-enabled"),
                "Enable voice only after confirming provider access, ConversationRelay onboarding and a usage budget.");
        return List.copyOf(checks);
    }

    private boolean matchesPublicOrigin(String domain) {
        if (domain.length() > 253 || !domain.matches(
                "(?i)[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?(?:\\.[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?)+")) {
            return false;
        }
        try {
            return domain.equalsIgnoreCase(URI.create(integrations.publicBaseUrl()).getHost());
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean passwordAccepted(String password) {
        return password.length() >= 16 && !password.isBlank()
                && !password.toLowerCase(Locale.ROOT).contains("change-me");
    }

    private static boolean consolePasswordAccepted(String password) {
        return passwordAccepted(password) && password.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    private String value(String key) { return environment.getProperty(key, ""); }

    private boolean enabled(String key) { return "true".equalsIgnoreCase(value(key)); }

    private static void add(List<PreflightCheck> checks, String name, boolean accepted, String failure) {
        checks.add(new PreflightCheck(name, accepted ? PreflightStatus.PASSED : PreflightStatus.FAILED,
                accepted ? "Deployment configuration accepted; no external connectivity verified." : failure));
    }
}
