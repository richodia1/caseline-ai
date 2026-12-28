package ai.caseline.services;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DemoDataService implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    private final boolean demo;
    public DemoDataService(JdbcTemplate jdbc, Clock clock, @Value("${caseline.demo}") boolean demo) {
        this.jdbc = jdbc; this.clock = clock; this.demo = demo;
    }
    @Override @Transactional
    public void run(ApplicationArguments args) {
        if (!demo || jdbc.queryForObject("SELECT COUNT(*) FROM fraud_case", Long.class) > 0) return;
        seed("CL-1006", "Rapid withdrawals after card reset", "ATM", "1800.00", "OPEN", 92, 0,
                "Four withdrawals were recorded within eight minutes.", "A card PIN reset was recorded 12 minutes before the first withdrawal.");
        seed("CL-1005", "New device and beneficiary", "MOBILE", "4250.00", "OPEN", 87, 1,
                "A first-seen device registered a new beneficiary.", "The requested amount exceeded the synthetic customer's usual transfer range.");
        seed("CL-1004", "Customer-confirmed unauthorised transfer", "WEB", "920.00", "CONFIRMED", 95, 3,
                "A fictional analyst recorded customer denial of the transfer.", "The fictional investigation outcome is confirmed fraud.");
        seed("CL-1003", "Unrecognised cash withdrawals", "ATM", "600.00", "CONFIRMED", 94, 5,
                "Two fictional ATM withdrawals were disputed by the customer.", "A fictional analyst recorded confirmed fraud after review.");
        seed("CL-1002", "Travel-related card activity", "ATM", "250.00", "CLEARED", 44, 7,
                "The customer confirmed the withdrawal during planned travel.", "A fictional analyst cleared the case as legitimate activity.");
        seed("CL-1001", "Repeated checkout attempts", "WEB", "1240.00", "ESCALATED", 78, 10,
                "Six payment attempts were recorded within five minutes.", "The case is awaiting a fictional Fraud Operations review.");
    }
    private void seed(String id, String title, String channel, String amount, String status, int risk, int days, String first, String second) {
        jdbc.update("INSERT INTO fraud_case VALUES (?,?,?,?,?,?,?,?,0)", id, title, channel, new BigDecimal(amount),
                "GBP", status, risk, OffsetDateTime.now(clock).minusDays(days));
        jdbc.update("INSERT INTO evidence VALUES (?,?,?,?)", id + "-E1", id, first, "Synthetic transaction log");
        jdbc.update("INSERT INTO evidence VALUES (?,?,?,?)", id + "-E2", id, second, "Synthetic investigation record");
    }
}
