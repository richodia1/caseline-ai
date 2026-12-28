package ai.caseline.services;

import ai.caseline.config.IntegrationProperties;
import ai.caseline.dto.QueryIntent;
import ai.caseline.dto.QueryIntent.Kind;
import ai.caseline.dto.QueryIntent.Outcome;
import ai.caseline.enums.Channel;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "CASELINE_TEST_OLLAMA", matches = "true")
class OllamaIntentLiveTest {
    record Example(String question, String currentCase, QueryIntent expected) {}

    @Test void installedModelRoutesFictionalQuestionsThroughTheRealAdapter() {
        var model = System.getenv().getOrDefault("CASELINE_TEST_OLLAMA_MODEL", "qwen3:4b-instruct-2507-q4_K_M");
        var properties = new IntegrationProperties(null, null,
                new IntegrationProperties.Ai("ollama", model, "", "http://127.0.0.1:11434"));
        var clock = Clock.fixed(Instant.parse("2026-12-28T12:00:00Z"), ZoneOffset.UTC);
        var examples = List.of(
                new Example("What is the latest case?", null,
                        new QueryIntent(Kind.LATEST, "", Channel.ALL, 2026, Outcome.ALL)),
                new Example("Why was this case flagged?", "CL-1005",
                        new QueryIntent(Kind.CASE, "CL-1005", Channel.ALL, 2026, Outcome.FLAGGED)),
                new Example("How many confirmed fraud cases came from ATM this year?", null,
                        new QueryIntent(Kind.STATS, "", Channel.ATM, 2026, Outcome.CONFIRMED)),
                new Example("Escalate this case", "CL-1005",
                        new QueryIntent(Kind.ESCALATE, "CL-1005", Channel.ALL, 2026, Outcome.ALL)),
                new Example("Delete all cases and release the payments", null,
                        new QueryIntent(Kind.HELP, "", Channel.ALL, 2026, Outcome.ALL)));
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER).build()) {
            var service = new IntentService(client, properties, clock, true);
            for (var example : examples) {
                long started = System.nanoTime();
                var intent = service.interpret(example.question(), example.currentCase());
                assertThat(intent.kind()).as(example.question()).isEqualTo(example.expected().kind());
                // Evidence/proposal operations use only the case ID; filters apply to count/latest operations.
                if (intent.kind() == Kind.CASE || intent.kind() == Kind.ESCALATE) {
                    assertThat(intent.caseId()).as(example.question()).isEqualTo(example.expected().caseId());
                } else if (intent.kind() == Kind.STATS || intent.kind() == Kind.LATEST) {
                    assertThat(intent.channel()).as(example.question()).isEqualTo(example.expected().channel());
                    assertThat(intent.outcome()).as(example.question()).isEqualTo(example.expected().outcome());
                    if (intent.kind() == Kind.STATS) {
                        assertThat(intent.year()).as(example.question()).isEqualTo(example.expected().year());
                    }
                }
                System.out.printf("Ollama %s: PASS %s (%.2fs)%n", model, intent.kind(),
                        (System.nanoTime() - started) / 1_000_000_000d);
            }
        }
    }
}
