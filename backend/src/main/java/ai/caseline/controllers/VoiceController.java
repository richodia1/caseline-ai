package ai.caseline.controllers;

import ai.caseline.services.RateLimitService;
import ai.caseline.services.TwilioRequestService;
import ai.caseline.services.VoiceAccessService;
import java.io.StringWriter;
import java.util.Map;
import javax.xml.stream.XMLOutputFactory;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
public class VoiceController {
    private final VoiceAccessService access;
    private final TwilioRequestService signatures;
    private final RateLimitService limits;
    public VoiceController(VoiceAccessService access, TwilioRequestService signatures, RateLimitService limits) {
        this.access = access; this.signatures = signatures; this.limits = limits;
    }
    @PostMapping(value = "/twilio/voice", produces = "application/xml", consumes = "application/x-www-form-urlencoded")
    public String incoming(@RequestParam Map<String,String> form, @RequestHeader(value="X-Twilio-Signature", required=false) String signature) {
        check("/twilio/voice", form, signature);
        limits.check("voice-incoming", 20);
        return twiml(null, true);
    }
    @PostMapping(value = "/twilio/voice/access", produces = "application/xml", consumes = "application/x-www-form-urlencoded")
    public String access(@RequestParam Map<String,String> form, @RequestHeader(value="X-Twilio-Signature", required=false) String signature) {
        check("/twilio/voice/access", form, signature);
        var ticket = access.exchange(form.getOrDefault("Digits", ""), form.getOrDefault("CallSid", ""));
        return twiml(ticket, false);
    }
    private void check(String path, Map<String,String> form, String signature) {
        if (!access.enabled()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE);
        if (!signatures.validate(path, form, signature, false) || !signatures.matchesAccount(form.get("AccountSid"))
                || !signatures.matchesNumber(form.get("To"))) throw new ResponseStatusException(HttpStatus.FORBIDDEN);
    }
    private String twiml(String ticket, boolean gather) {
        try {
            var buffer = new StringWriter();
            var xml = XMLOutputFactory.newFactory().createXMLStreamWriter(buffer);
            xml.writeStartDocument(); xml.writeStartElement("Response");
            if (gather) {
                xml.writeStartElement("Gather"); xml.writeAttribute("input", "dtmf"); xml.writeAttribute("numDigits", "8");
                xml.writeAttribute("timeout", "15"); xml.writeAttribute("method", "POST");
                xml.writeAttribute("action", signatures.origin() + "/twilio/voice/access");
                xml.writeStartElement("Say"); xml.writeCharacters("Welcome to CaseLine AI, a fictional case demonstration. Enter your eight digit console access code. This is an AI assistant; conversation text is stored for seven days. No audio is recorded by this application.");
                xml.writeEndElement(); xml.writeEndElement();
            } else if (ticket != null) {
                xml.writeStartElement("Connect"); xml.writeStartElement("ConversationRelay");
                xml.writeAttribute("url", signatures.socketUrl("/twilio/relay/" + ticket));
                xml.writeAttribute("welcomeGreeting", "Access verified. Ask about the latest case, recorded evidence, or case statistics.");
                xml.writeAttribute("language", "en-US"); xml.writeAttribute("interruptible", "true");
                xml.writeAttribute("hints", "CaseLine,CL-1006,ATM,escalate,confirm escalation");
                xml.writeEndElement(); xml.writeEndElement();
            } else {
                xml.writeStartElement("Say"); xml.writeCharacters("Access was not accepted. Generate a new code in the console and call again."); xml.writeEndElement();
            }
            xml.writeEmptyElement("Hangup"); xml.writeEndElement(); xml.writeEndDocument(); xml.close();
            return buffer.toString();
        } catch (Exception e) { throw new IllegalStateException("Unable to build voice response"); }
    }
}
