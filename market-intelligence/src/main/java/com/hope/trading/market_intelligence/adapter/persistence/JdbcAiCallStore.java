package com.hope.trading.market_intelligence.adapter.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.market_intelligence.application.port.AiCallStore;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

/** Each write has its own transaction: a refused record must not spoil the one of the caller. */
@Repository
public class JdbcAiCallStore implements AiCallStore {
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public JdbcAiCallStore(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void submitted(Call call, Sent sent, Object request) {
        insert(call, sent, request, "SUBMITTED", null);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notSent(Call call, Object request, String errorType) {
        insert(call, null, request, "NOT_SENT", errorType);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finished(UUID executionId, Outcome outcome) {
        jdbc.update("UPDATE ai_interpretation_calls SET status = ?, error_type = ?, error_message = ?, answer = ?,"
                        + " raw_output = ?, provider = COALESCE(provider, ?), model = COALESCE(model, ?),"
                        + " completed_at = ? WHERE execution_id = ? AND status = 'SUBMITTED'",
                outcome.status(), outcome.errorType(), outcome.errorMessage(), json(outcome.answer()),
                outcome.rawOutput(), outcome.provider(), outcome.model(), now(), executionId);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void abandoned(UUID executionId) {
        jdbc.update("UPDATE ai_interpretation_calls SET status = 'ABANDONED', completed_at = ?"
                + " WHERE execution_id = ? AND status = 'SUBMITTED'", now(), executionId);
    }

    private void insert(Call call, Sent sent, Object request, String status, String errorType) {
        OffsetDateTime at = now();
        jdbc.update("INSERT INTO ai_interpretation_calls (call_id, execution_id, phase, research_mode, capabilities,"
                        + " market_id, provider, model, instruction, message, sent_reported, output_schema,"
                        + " max_output_tokens, status, error_type, submitted_at, completed_at)"
                        + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                UUID.randomUUID(), call.executionId(), call.phase(), call.researchMode(),
                String.join(",", call.capabilities()), call.marketId(),
                sent == null ? null : sent.provider(), sent == null ? null : sent.model(),
                sent == null ? null : sent.instruction(), sent == null ? json(request) : sent.message(), sent != null,
                sent == null ? null : sent.outputSchema(), sent == null ? null : sent.maxOutputTokens(),
                status, errorType, at, "SUBMITTED".equals(status) ? null : at);
    }

    private String json(Object value) {
        if (value == null) return null;
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("AI call record cannot be written", error);
        }
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
