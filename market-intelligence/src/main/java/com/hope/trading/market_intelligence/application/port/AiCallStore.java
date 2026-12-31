package com.hope.trading.market_intelligence.application.port;

import java.util.List;
import java.util.UUID;

/**
 * What the AI Engine received for an interpretation and what came back. Kept to
 * explain and compare answers: nothing reads it to decide anything.
 */
public interface AiCallStore {
    /** The call as Market Intelligence made it. */
    record Call(UUID executionId, String phase, String researchMode, List<String> capabilities, UUID marketId) {
    }

    /** What the AI Engine says the provider receives. */
    record Sent(String provider, String model, String instruction, String message, String outputSchema,
                Integer maxOutputTokens) {
    }

    /** How a call ended. */
    record Outcome(String status, String errorType, String errorMessage, Object answer, String rawOutput,
                   String provider, String model) {
    }

    /** @param sent null when the engine did not report it: the request is then kept instead. */
    void submitted(Call call, Sent sent, Object request);

    void notSent(Call call, Object request, String errorType);

    /** Does nothing for a call which already ended. */
    void finished(UUID executionId, Outcome outcome);

    void abandoned(UUID executionId);
}
