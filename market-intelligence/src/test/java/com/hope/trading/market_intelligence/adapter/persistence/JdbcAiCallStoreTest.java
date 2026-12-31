package com.hope.trading.market_intelligence.adapter.persistence;

import com.hope.trading.market_intelligence.application.port.AiCallStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class JdbcAiCallStoreTest {
    @Autowired
    private JdbcAiCallStore store;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void keepsWhatWasSentAndTheFirstEnd() {
        UUID execution = UUID.randomUUID();
        store.submitted(call(execution),
                new AiCallStore.Sent("mock", "fixture", "Instruction ", " {\"a\":1}", "schema", 1500), "unused");

        store.finished(execution, new AiCallStore.Outcome("COMPLETED", null, null,
                Map.of("marketSummary", "Calm"), null, "other", "other"));
        store.abandoned(execution);

        assertThat(row(execution))
                .containsEntry("instruction", "Instruction ").containsEntry("message", " {\"a\":1}")
                .containsEntry("sent_reported", true).containsEntry("status", "COMPLETED")
                .containsEntry("provider", "mock").containsEntry("answer", "{\"marketSummary\":\"Calm\"}")
                .containsEntry("capabilities", "ai-market-reasoning");
    }

    @Test
    void keepsTheRequestWhenTheEngineDidNotSayWhatItSent() {
        UUID refused = UUID.randomUUID();
        UUID silent = UUID.randomUUID();
        store.notSent(call(refused), Map.of("at", Instant.parse("2027-01-04T10:00:00Z")), "FeignException");
        store.submitted(call(silent), null, Map.of("objective", "Watch"));
        store.abandoned(silent);

        assertThat(row(refused)).containsEntry("status", "NOT_SENT").containsEntry("error_type", "FeignException")
                .containsEntry("sent_reported", false);
        assertThat((String) row(refused).get("message")).contains("2027-01-04T10:00:00Z");
        assertThat(row(silent)).containsEntry("status", "ABANDONED").containsEntry("message", "{\"objective\":\"Watch\"}");
    }

    private AiCallStore.Call call(UUID execution) {
        return new AiCallStore.Call(execution, "INITIAL", "THESIS_INTERPRETATION",
                List.of("ai-market-reasoning"), UUID.randomUUID());
    }

    private Map<String, Object> row(UUID execution) {
        return jdbc.queryForMap("SELECT * FROM ai_interpretation_calls WHERE execution_id = ?", execution);
    }
}
