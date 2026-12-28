package com.hope.trading.market_intelligence.adapter.web;

/** What the trader can do after a refusal (ADR-108). */
public enum NextStep {
    CORRECT_REQUEST,
    RETRY_LATER,
    ACT_FIRST,
    /** The outcome of an order or a close is not known: check it before anything else. */
    CHECK_OUTCOME
}
