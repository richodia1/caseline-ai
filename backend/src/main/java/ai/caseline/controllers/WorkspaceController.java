package ai.caseline.controllers;

import ai.caseline.entities.AuditEvent;
import ai.caseline.entities.CaseRecord;
import ai.caseline.repositories.AuditRepository;
import ai.caseline.repositories.CaseRepository;
import ai.caseline.services.ConversationService;
import ai.caseline.services.IntentService;
import ai.caseline.services.VoiceAccessService;
import ai.caseline.dto.ConversationReply;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v1")
public class WorkspaceController {
    private final CaseRepository cases;
    private final AuditRepository audit;
    private final ConversationService conversations;
    private final VoiceAccessService voice;
    private final IntentService intents;
    private final boolean demo;
    public WorkspaceController(CaseRepository cases, AuditRepository audit, ConversationService conversations,
                               VoiceAccessService voice, IntentService intents, @Value("${caseline.demo}") boolean demo) {
        this.cases = cases; this.audit = audit; this.conversations = conversations; this.voice = voice; this.intents = intents; this.demo = demo;
    }
    private boolean write(Authentication auth) { return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_OPERATOR")); }
    @GetMapping("/session")
    public Map<String,Object> session(Authentication auth, CsrfToken csrf) {
        boolean signedIn = auth != null && !(auth instanceof AnonymousAuthenticationToken);
        return Map.of("username", signedIn ? auth.getName() : "", "canWrite", signedIn && write(auth),
                "csrfToken", csrf.getToken(), "demo", demo, "aiMode", intents.mode(), "voiceEnabled", signedIn && voice.enabled());
    }
    @GetMapping("/cases") public List<CaseRecord> cases() { return cases.list(); }
    @GetMapping("/cases/{id}") public CaseRecord detail(@PathVariable String id) {
        return cases.find(id).orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }
    @GetMapping("/audit") public List<AuditEvent> audit() { return audit.recent(); }
    @PostMapping("/conversations") public Map<String,String> create(Authentication auth) {
        return Map.of("id", conversations.create(auth.getName(), write(auth), "CONSOLE"));
    }
    @GetMapping("/conversations") public List<Map<String,Object>> conversations(Authentication auth) {
        return conversations.recent(auth.getName());
    }
    public record Question(@NotBlank @Size(max=1000) String text) { }
    @PostMapping("/conversations/{id}/turns") public ConversationReply turn(@PathVariable String id, @Valid @RequestBody Question question, Authentication auth) {
        return conversations.turn(id, auth.getName(), question.text());
    }
    @GetMapping("/conversations/{id}/turns") public List<Map<String,Object>> history(@PathVariable String id, Authentication auth) {
        return conversations.history(id, auth.getName());
    }
    @PostMapping("/voice/access-codes") public VoiceAccessService.AccessCode code(Authentication auth) {
        return voice.issue(auth.getName(), write(auth));
    }
}
