package com.hope.trading.market_intelligence.application.port;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Asks the AI Engine for conditions where the four-hour forecast could be wrong (Story 0321). The answer is a proposal
 * for research. It gives no authority and is never a trading input.
 */
public interface ConditionDiscoveryPort {
    Answer discover(Question question);

    record Question(UUID executionId, String context, List<String> facts, int count) { }

    record Condition(String id, List<String> facts, String claim, String mechanism) { }

    record Draft(List<Condition> hypotheses, List<String> wishlist) { }

    /** A refusal is the reason why the AI Engine rejects the whole answer, or null. */
    record Answer(UUID executionId, String provider, String model, String classification, String contractVersion,
                  String instruction, Instant invocationAt, Instant completionAt, Draft draft, String refusal) { }
}
