package com.hope.trading.market_intelligence.adapter.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.hope.trading.market_intelligence.application.reading.TradeIdeaCheck;

import java.util.UUID;

/** The check of an idea, with the identifier of the idea when it was kept (Story 0313). */
public record KeptIdeaCheck(@JsonInclude(JsonInclude.Include.NON_NULL) UUID ideaId,
                            @JsonUnwrapped TradeIdeaCheck check) { }
