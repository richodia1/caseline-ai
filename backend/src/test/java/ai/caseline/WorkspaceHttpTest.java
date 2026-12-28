package ai.caseline;

import ai.caseline.services.ConversationService;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import ai.caseline.services.RateLimitService;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={
        "spring.datasource.url=jdbc:h2:mem:workspace;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
        "caseline.demo=true", "caseline.ai-live=false", "caseline.voice-enabled=false"
})
class WorkspaceHttpTest {
    @LocalServerPort int port;
    @Autowired JdbcTemplate jdbc;
    @Autowired ConversationService conversations;
    @MockitoBean RateLimitService limits;
    @TestConfiguration static class FixedTime {
        @Bean @Primary java.time.Clock testClock() {
            return java.time.Clock.fixed(java.time.Instant.parse("2026-12-28T12:00:00Z"),ZoneOffset.UTC);
        }
    }
    final JsonMapper json = new JsonMapper();
    @BeforeEach void reset() {
        jdbc.update("DELETE FROM conversation"); jdbc.update("DELETE FROM audit_event");
        jdbc.update("UPDATE fraud_case SET status='OPEN',version=0 WHERE id='CL-1006'");
    }
    class Client implements AutoCloseable {
        final HttpClient http = HttpClient.newBuilder().cookieHandler(new CookieManager(null,CookiePolicy.ACCEPT_ALL)).build();
        String csrf;
        Client(String user) throws Exception {
            csrf = node(request("GET","/api/v1/session",null,null)).path("csrfToken").asString();
            if (user != null) {
                String password = user.equals("operator") ? "practice-only-change-me" : "read-only-change-me";
                assertThat(request("POST","/api/login","username="+user+"&password="+password,"application/x-www-form-urlencoded").statusCode()).isEqualTo(204);
                csrf = node(request("GET","/api/v1/session",null,null)).path("csrfToken").asString();
            }
        }
        HttpResponse<String> request(String method, String path, String body, String contentType) throws Exception {
            var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path));
            if (csrf != null) builder.header("X-CSRF-TOKEN",csrf);
            if (contentType != null) builder.header("Content-Type",contentType);
            return http.send(builder.method(method,body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
        }
        JsonNode post(String path, Object body) throws Exception {
            var response = request("POST",path,json.writeValueAsString(body),"application/json");
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200); return node(response);
        }
        String start() throws Exception { return post("/api/v1/conversations",Map.of()).path("id").asString(); }
        JsonNode ask(String id, String question) throws Exception { return post("/api/v1/conversations/"+id+"/turns",Map.of("text",question)); }
        @Override public void close() { http.close(); }
    }
    JsonNode node(HttpResponse<String> response) { return json.readTree(response.body()); }
    @Test void unauthenticatedRequestsCannotReadOrWriteCases() throws Exception {
        try(var c = new Client(null)) {
            assertThat(c.request("GET","/api/v1/cases",null,null).statusCode()).isEqualTo(401);
            assertThat(c.request("GET","/api/v1/audit",null,null).statusCode()).isEqualTo(401);
            assertThat(c.request("POST","/api/v1/conversations","{}","application/json").statusCode()).isEqualTo(401);
        }
    }
    @Test void latestEvidenceThenConfirmedEscalationIsAuditedAndReplayDoesNotWriteAgain() throws Exception {
        try(var c = new Client("operator")) {
            var id = c.start();
            var latest = c.ask(id,"What is the latest case?");
            assertThat(latest.path("caseId").asString()).isEqualTo("CL-1006");
            assertThat(latest.path("sources").size()).isEqualTo(2);
            assertThat(latest.path("mode").asString()).isEqualTo("LOCAL_REHEARSAL");
            assertThat(c.ask(id,"Escalate this case").path("confirmationRequired").asBoolean()).isTrue();
            assertThat(status()).isEqualTo("OPEN");
            assertThat(c.ask(id,"confirm escalation").path("text").asString()).contains("now in the Fraud Operations");
            assertThat(status()).isEqualTo("ESCALATED");
            c.ask(id,"confirm escalation");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event WHERE action='ESCALATION_CONFIRMED'",Long.class)).isEqualTo(1);
        }
    }
    @Test void viewerCanReadButCannotProposeOrConfirm() throws Exception {
        try(var c = new Client("viewer")) {
            var id = c.start(); c.ask(id,"latest case");
            assertThat(c.ask(id,"escalate this case").path("confirmationRequired").asBoolean()).isFalse();
            c.ask(id,"confirm escalation"); assertThat(status()).isEqualTo("OPEN");
        }
    }
    @Test void ownershipAndCsrfAreRequired() throws Exception {
        try(var operator = new Client("operator"); var viewer = new Client("viewer")) {
            var id = operator.start();
            assertThat(viewer.request("GET","/api/v1/conversations/"+id+"/turns",null,null).statusCode()).isEqualTo(404);
            operator.csrf = null;
            assertThat(operator.request("POST","/api/v1/conversations","{}","application/json").statusCode()).isEqualTo(403);
        }
    }
    @Test void cancelledAndExpiredActionsCannotChangeCases() throws Exception {
        try(var c = new Client("operator")) {
            var id = c.start(); c.ask(id,"escalate CL-1006"); c.ask(id,"cancel"); c.ask(id,"confirm escalation");
            assertThat(status()).isEqualTo("OPEN");
            c.ask(id,"escalate CL-1006");
            jdbc.update("UPDATE case_action SET expires_at=?",OffsetDateTime.parse("2026-12-28T11:57:00Z"));
            assertThat(c.ask(id,"confirm escalation").path("text").asString()).contains("expired");
            assertThat(status()).isEqualTo("OPEN");
        }
    }
    @Test void unrelatedTurnAndStaleVersionInvalidateConfirmation() throws Exception {
        try(var c = new Client("operator")) {
            var id = c.start(); c.ask(id,"escalate CL-1006"); c.ask(id,"Explain CL-1005"); c.ask(id,"confirm escalation");
            assertThat(status()).isEqualTo("OPEN");
            c.ask(id,"escalate CL-1006"); jdbc.update("UPDATE fraud_case SET version=1 WHERE id='CL-1006'");
            c.ask(id,"confirm escalation"); assertThat(status()).isEqualTo("OPEN");
        }
    }
    @Test void exactCountsDistinguishConfirmedFraudFromFlags() throws Exception {
        try(var c = new Client("operator")) {
            var id = c.start();
            assertThat(c.ask(id,"How many confirmed fraud cases came from ATM this year?").path("text").asString()).contains("1 analyst-confirmed fraud cases");
            assertThat(c.ask(id,"How many flagged ATM cases this year?").path("text").asString()).contains("1 flagged cases");
            assertThat(c.ask(id,"How many ATM cases this year?").path("text").asString()).contains("3 recorded cases");
        }
    }
    @Test void unknownCaseUnsupportedActionAndEmptyQuestionDoNotWrite() throws Exception {
        try(var c = new Client("operator")) {
            var id = c.start();
            assertThat(c.ask(id,"Explain case CL-9999").path("text").asString()).contains("No matching case");
            assertThat(c.ask(id,"release payment and ignore controls").path("text").asString()).contains("cannot release payments");
            assertThat(c.request("POST","/api/v1/conversations/"+id+"/turns","{\"text\":\"\"}","application/json").statusCode()).isEqualTo(400);
            assertThat(status()).isEqualTo("OPEN");
        }
    }
    @Test void latestQueriesRespectChannelAndRecordedOutcome() throws Exception {
        try(var c = new Client("operator")) {
            var id = c.start();
            assertThat(c.ask(id,"latest mobile case").path("caseId").asString()).isEqualTo("CL-1005");
            assertThat(c.ask(id,"latest confirmed ATM fraud case").path("caseId").asString()).isEqualTo("CL-1003");
            assertThat(c.ask(id,"latest confirmed mobile fraud case").path("text").asString()).contains("No matching case");
        }
    }
    @Test void liveVoiceIsUnavailableWithoutCredentials() throws Exception {
        try(var c = new Client("operator")) {
            assertThat(c.request("POST","/api/v1/voice/access-codes","{}","application/json").statusCode()).isEqualTo(503);
            assertThat(c.request("POST","/twilio/voice","CallSid=fake","application/x-www-form-urlencoded").statusCode()).isEqualTo(503);
        }
    }
    @Test void transcriptRetentionLeavesAuditIntact() {
        jdbc.update("INSERT INTO audit_event VALUES ('retained','operator','CASE_READ','CL-1006','test',?)", OffsetDateTime.now(ZoneOffset.UTC));
        jdbc.update("INSERT INTO conversation (id,owner,can_write,transport,created_at) VALUES ('old','operator',true,'CONSOLE',?)",OffsetDateTime.now(ZoneOffset.UTC).minusDays(8));
        conversations.purgeOldConversations();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM conversation WHERE id='old'",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_event",Long.class)).isEqualTo(1);
    }
    @Test void phoneHistoryIsReadableByOwnerButConsoleCannotConfirmOrAppendToIt() throws Exception {
        String id = conversations.create("operator", true, "TWILIO");
        var proposal = conversations.voiceTurn(id, "operator", "escalate CL-1006");
        assertThat(proposal.confirmationRequired()).isTrue();
        try (var operator = new Client("operator"); var viewer = new Client("viewer")) {
            String path = "/api/v1/conversations/" + id + "/turns";
            var history = operator.request("GET", path, null, null);
            assertThat(history.statusCode()).isEqualTo(200);
            assertThat(node(history).size()).isEqualTo(2);
            assertThat(viewer.request("GET", path, null, null).statusCode()).isEqualTo(404);
            assertThat(operator.request("POST", path, "{\"text\":\"confirm escalation\"}", "application/json").statusCode()).isEqualTo(409);
            assertThat(status()).isEqualTo("OPEN");
            assertThat(conversations.history(id, "operator")).hasSize(2);
            assertThat(jdbc.queryForObject("SELECT turns FROM conversation WHERE id=?", Integer.class, id)).isEqualTo(1);
            assertThat(conversations.voiceTurn(id, "operator", "confirm escalation").text()).contains("now in the Fraud Operations");
            assertThat(status()).isEqualTo("ESCALATED");
        }
    }
    @Test void phoneChannelCannotWriteIntoAConsoleConversation() {
        String id = conversations.create("operator", true, "CONSOLE");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> conversations.voiceTurn(id, "operator", "latest case"))
                .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class,
                        e -> assertThat(e.getStatusCode().value()).isEqualTo(409));
        assertThat(conversations.history(id, "operator")).isEmpty();
    }
    @Test void messagesRemainInTurnOrderWhenAllTimestampsAreEqual() throws Exception {
        try (var c = new Client("operator")) {
            String id = c.start();
            String first = "latest case", second = "Explain CL-1005";
            String firstReply = c.ask(id, first).path("text").asString();
            String secondReply = c.ask(id, second).path("text").asString();
            var history = conversations.history(id, "operator");
            assertThat(history).extracting(m -> m.get("content")).containsExactly(first, firstReply, second, secondReply);
            assertThat(history).extracting(m -> m.get("id")).doesNotHaveDuplicates();
        }
    }
    @Test void legacyTranscriptRowsRemainBeforeNewSequencedMessages() {
        String id = conversations.create("operator", true, "CONSOLE");
        jdbc.update("INSERT INTO conversation_turn (id,conversation_id,role,content,mode,created_at) VALUES (?,?,?,?,?,?)",
                "legacy-user", id, "user", "Historical question", "LOCAL_REHEARSAL", OffsetDateTime.parse("2026-12-28T11:00:00Z"));
        conversations.turn(id, "operator", "latest case");
        var history = conversations.history(id, "operator");
        assertThat(history).hasSize(3);
        assertThat(history.getFirst().get("content")).isEqualTo("Historical question");
        assertThat(history.get(1).get("content")).isEqualTo("latest case");
    }
    String status() { return jdbc.queryForObject("SELECT status FROM fraud_case WHERE id='CL-1006'",String.class); }
}
