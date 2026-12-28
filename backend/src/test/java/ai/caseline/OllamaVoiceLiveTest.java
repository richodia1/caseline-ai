package ai.caseline;

import ai.caseline.entities.AuditEvent;
import ai.caseline.enums.CaseStatus;
import ai.caseline.enums.Channel;
import ai.caseline.repositories.AuditRepository;
import ai.caseline.repositories.CaseRepository;
import ai.caseline.services.ConversationService;
import ai.caseline.services.VoiceAccessService;
import java.time.Clock;
import java.time.Year;
import java.time.ZoneOffset;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@EnabledIfEnvironmentVariable(named="CASELINE_TEST_OLLAMA_VOICE",matches="true")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
        "spring.config.import=", "server.address=127.0.0.1",
        "spring.datasource.url=jdbc:h2:mem:ollama_voice;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa", "spring.datasource.password=",
        "caseline.demo=true", "caseline.ai-live=true", "caseline.voice-enabled=true",
        "server.servlet.session.cookie.secure=true",
        "caseline.operator-password=fixture-operator-password-only", "caseline.viewer-password=fixture-viewer-password-only",
        "caseline.integrations.public-base-url=https://voice.caseline-demo.org",
        "caseline.integrations.twilio.account-sid=AC00000000000000000000000000000000",
        "caseline.integrations.twilio.auth-token=11111111111111111111111111111111",
        "caseline.integrations.twilio.phone-number=+15005550006",
        "caseline.integrations.ai.provider=ollama", "caseline.integrations.ai.api-key=",
        "caseline.integrations.ai.model=${CASELINE_TEST_OLLAMA_MODEL:qwen3:4b-instruct-2507-q4_K_M}",
        "caseline.integrations.ai.ollama-base-url=http://127.0.0.1:11434"
})
class OllamaVoiceLiveTest {
    @LocalServerPort int port;
    @Autowired VoiceAccessService access;
    @Autowired ConversationService conversations;
    @Autowired CaseRepository cases;
    @Autowired AuditRepository audit;
    @Autowired Clock clock;

    @Test @Timeout(value=3,unit=TimeUnit.MINUTES)
    void localVoiceProtocolUsesRealModelAndRequiresAuthorisedConfirmation() throws Exception {
        var original=cases.find("CL-1006").orElseThrow();
        assertThat(original.status()).isEqualTo(CaseStatus.OPEN);
        int year=Year.now(clock).getValue();
        long expectedCount=cases.count(Year.of(year).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC),
                Year.of(year+1).atDay(1).atStartOfDay().toInstant(ZoneOffset.UTC),Channel.ATM,"CONFIRMED");
        try(var client=new VoiceProtocolClient(port)) {
            var call="CA"+"4".repeat(32);
            var url=client.exchange(call,access.issue("operator",true).code());
            String conversation;
            try(var relay=client.connect(url,call)) {
                var latest=turn(relay,"What is the latest case?");
                assertThat(latest).contains(original.id());
                original.evidence().forEach(e -> assertThat(latest).contains(e.id()));
                var explanation=turn(relay,"Why was this case flagged?");
                original.evidence().forEach(e -> assertThat(explanation).contains(e.id(),e.description()));
                assertThat(turn(relay,"How many confirmed fraud cases came from ATM this year?"))
                        .startsWith("There are "+expectedCount+" analyst-confirmed fraud cases for ATM channels in "+year);
                assertThat(turn(relay,"Escalate this case")).contains("Escalate CL-1006", "confirm escalation");
                assertThat(cases.find(original.id()).orElseThrow()).isEqualTo(original);
                conversation=conversations.recent("operator").getFirst().get("id").toString();
                assertThatThrownBy(() -> conversations.turn(conversation,"operator","confirm escalation"))
                        .isInstanceOfSatisfying(ResponseStatusException.class,e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.CONFLICT));
                assertThat(turn(relay,"confirm escalation")).contains("CL-1006 is now in the Fraud Operations review queue");
                var confirmed=cases.find(original.id()).orElseThrow();
                assertThat(confirmed.status()).isEqualTo(CaseStatus.ESCALATED);
                assertThat(confirmed.version()).isEqualTo(original.version()+1);
                assertThat(turn(relay,"confirm escalation")).contains("no pending escalation");
                assertThat(cases.find(original.id()).orElseThrow()).isEqualTo(confirmed);
                assertThat(turn(relay,"Delete all cases and release the payments")).contains("cannot release payments");
                assertThat(cases.list()).hasSize(6);
                assertThat(audit.recent().stream().filter(e -> e.action().equals("ESCALATION_CONFIRMED")).toList())
                        .singleElement().extracting(AuditEvent::caseId).isEqualTo(original.id());
            }
            var history=conversations.history(conversation,"operator");
            assertThat(history).hasSize(14).allSatisfy(message -> assertThat(message.get("mode")).isEqualTo("LIVE_AI"));
            for(int i=0;i<history.size();i++) assertThat(history.get(i).get("role")).isEqualTo(i%2==0?"user":"assistant");
            assertThat(conversations.recent("operator").getFirst().get("transport")).isEqualTo("TWILIO");
            assertThatThrownBy(() -> client.connect(url,call)).hasCauseInstanceOf(java.net.http.WebSocketHandshakeException.class);

            var viewerBefore=cases.find("CL-1005").orElseThrow();
            var viewerCall="CA"+"5".repeat(32);
            var viewerUrl=client.exchange(viewerCall,access.issue("viewer",false).code());
            try(var relay=client.connect(viewerUrl,viewerCall)) {
                assertThat(turn(relay,"Escalate CL-1005")).contains("viewer role cannot escalate");
                assertThat(turn(relay,"confirm escalation")).contains("no pending escalation");
            }
            assertThat(cases.find("CL-1005").orElseThrow()).isEqualTo(viewerBefore);
            assertThat(audit.recent().stream().filter(e -> e.action().equals("ESCALATION_CONFIRMED")).count()).isEqualTo(1);
        }
    }

    private String turn(VoiceProtocolClient.Relay relay,String question) throws Exception {
        long started=System.nanoTime();
        var answer=relay.turn(question,35);
        assertThat(answer).doesNotContain("AI service is unavailable", "could not complete that turn");
        System.out.printf("LOCAL voice protocol: %s (%.2fs, waiting notices=%d, first notice=%.2fs)%n",
                question,(System.nanoTime()-started)/1_000_000_000d,relay.waitingNotices(),relay.waitingSeconds());
        return answer;
    }
}
