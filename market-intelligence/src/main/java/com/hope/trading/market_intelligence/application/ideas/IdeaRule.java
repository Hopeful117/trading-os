package com.hope.trading.market_intelligence.application.ideas;

import com.hope.trading.market_intelligence.application.forecast.RangeForecastCalculator.Candle;
import com.hope.trading.market_intelligence.domain.tradeplan.TradeDirection;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Gives a trade idea from finished candles of one hour (Story 0298). It is the same as in the test bench of
 * research/ml. A change needs a new name, so that the results of the old one stay true.
 */
public interface IdeaRule {
    String name();

    /** The markets of the past test. The rule is not used on another one. */
    List<String> markets();

    /** With fewer candles, the rule gives no answer. */
    int neededCandles();

    /** A hole in this number of last candles changes the answer too much. */
    int candlesWithoutHole();

    BigDecimal stopInAtr();

    BigDecimal targetInR();

    PastTest pastTest();

    /** From the oldest to the newest candle. Empty most of the time. */
    Optional<Signal> read(List<Candle> candles);

    /** The numbers that explain the idea. */
    record Signal(TradeDirection direction, double atr, Map<String, Double> facts) { }

    /** After costs, in R. The interval covers 95 % of the possible averages. */
    record PastTest(LocalDate from, LocalDate to, int trades, BigDecimal averageR, BigDecimal lowR, BigDecimal highR,
                    int gainsOutOf100, String source) { }
}
