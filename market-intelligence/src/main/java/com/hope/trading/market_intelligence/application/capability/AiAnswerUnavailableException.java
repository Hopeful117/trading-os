package com.hope.trading.market_intelligence.application.capability;

/** The AI gave no answer: the capability failed, and the analysis says so. */
public final class AiAnswerUnavailableException extends RuntimeException {
    AiAnswerUnavailableException(String message) {
        super(message);
    }
}
