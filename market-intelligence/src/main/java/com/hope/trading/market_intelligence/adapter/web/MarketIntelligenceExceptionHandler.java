package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.application.reading.MarketReadingException;
import com.hope.trading.market_intelligence.application.scan.ActiveScanException;
import com.hope.trading.market_intelligence.application.research.ResearchException;
import com.hope.trading.market_intelligence.application.research.HistoricalResearchException;
import com.hope.trading.market_intelligence.application.execution.AnalysisExecutionNotFoundException;
import com.hope.trading.market_intelligence.application.scope.ActiveScanScopeResolutionException;
import com.hope.trading.market_intelligence.application.tradeplan.TradePlanRiskHandoffException;
import com.hope.trading.market_intelligence.application.tradeplan.TradePlanIdempotencyException;
import com.hope.trading.market_intelligence.application.ai.OpportunityInterpretationRejectedException;
import com.hope.trading.market_intelligence.application.ai.OpportunityInterpretationIdempotencyException;
import com.hope.trading.market_intelligence.domain.execution.IllegalExecutionTransitionException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

@RestControllerAdvice
public class MarketIntelligenceExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(MarketIntelligenceExceptionHandler.class);
    @ExceptionHandler(TradePlanRiskHandoffException.class)
    ResponseEntity<Map<String, String>> tradePlanRiskHandoff(
            TradePlanRiskHandoffException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(TradePlanIdempotencyException.class)
    ResponseEntity<Map<String, String>> tradePlanIdempotency(
            TradePlanIdempotencyException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(AnalysisExecutionNotFoundException.class)
    ResponseEntity<Map<String, String>> notFound(AnalysisExecutionNotFoundException exception) {
        return Refusals.body(404, "ANALYSIS_NOT_FOUND", exception.getMessage());
    }

    @ExceptionHandler(ActiveScanScopeResolutionException.class)
    ResponseEntity<Map<String, String>> activeScanScopeResolution(
            ActiveScanScopeResolutionException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(ActiveScanException.class)
    ResponseEntity<Map<String, String>> activeScan(ActiveScanException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(MarketReadingException.class)
    ResponseEntity<Map<String, String>> marketReading(MarketReadingException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(ResearchException.class)
    ResponseEntity<Map<String, String>> research(ResearchException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(HistoricalResearchException.class)
    ResponseEntity<Map<String, String>> historicalResearch(HistoricalResearchException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(IllegalExecutionTransitionException.class)
    ResponseEntity<Map<String, String>> conflict(RuntimeException exception) {
        log.warn("Runtime request rejected as conflict: {}", exception.getMessage());
        return Refusals.body(409, "ANALYSIS_STATE_CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(OpportunityInterpretationRejectedException.class)
    ResponseEntity<Map<String, String>> opportunityInterpretationRejected(
            OpportunityInterpretationRejectedException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(OpportunityInterpretationIdempotencyException.class)
    ResponseEntity<Map<String, String>> opportunityInterpretationIdempotency(
            OpportunityInterpretationIdempotencyException exception) {
        return Refusals.body(409, "IDEMPOTENCY_CONFLICT", exception.getMessage());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalidRequest(IllegalArgumentException exception) {
        return Refusals.body(400, "INVALID_REQUEST", exception.getMessage());
    }

    /** The reason starts with the code. Without this, the framework hides it from the client. */
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> refused(ResponseStatusException exception) {
        int status = exception.getStatusCode().value();
        String reason = exception.getReason();
        String code = reason == null || reason.isBlank() ? "HTTP_" + status : reason.split(":", 2)[0];
        return Refusals.body(status, code, reason);
    }
}
