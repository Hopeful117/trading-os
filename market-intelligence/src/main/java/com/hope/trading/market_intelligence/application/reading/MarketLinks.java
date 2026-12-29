package com.hope.trading.market_intelligence.application.reading;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Which currency leads, and which markets move together (Story 0281). Nothing stores it. */
public record MarketLinks(
        Instant calculatedAt,
        Rules rules,
        List<Market> markets,
        Ranking currencies,
        List<Link> links,
        List<NotLinked> notCalculated,
        List<NotRead> notRead
) {
    /** Common choices. Nobody measured whether these facts come before a gain. */
    public record Rules(BigDecimal linkedFrom, int linkDays, int minimumLinkDays, int minimumCurrencies,
                        boolean measuredOnPastResults) { }

    /** The name is the one used in the links. */
    public record Market(UUID marketId, String name, LocalDate lastFinishedDay) { }

    public enum PeriodEnd {
        /** The prices of now, not older than pricesFrom. */
        NOW,
        /** At least one market has no price after its last finished day, so all of them stop there. */
        LAST_FINISHED_DAY
    }

    public enum RankingProblem { NOT_ENOUGH_CURRENCIES, NOT_ENOUGH_DAYS }

    /** With a problem, the periods are empty. The markets left out bring nothing new to the ranking. */
    public record Ranking(RankingProblem problem, PeriodEnd until, Instant pricesFrom, List<String> marketsUsed,
                          List<LeftOut> marketsLeftOut, List<Period> periods) { }

    public enum LeftOutReason { NOT_A_CURRENCY_PAIR, NO_DOLLAR_IN_THE_PAIR, CURRENCY_ALREADY_READ }

    public record LeftOut(String market, LeftOutReason reason) { }

    /** From the close of {@code sinceCloseOf}. The strongest currency is first. */
    public record Period(int days, LocalDate sinceCloseOf, List<CurrencyChange> currencies) { }

    /** Against the average of the other currencies of the list. */
    public record CurrencyChange(String currency, BigDecimal changePercent) { }

    /** From −1, opposite moves, to 1, moves together. */
    public record Link(String first, String second, BigDecimal value, int days, boolean linked) { }

    public enum NotLinkedReason { NOT_ENOUGH_COMMON_DAYS, NO_MOVE }

    public record NotLinked(String first, String second, int commonDays, NotLinkedReason reason) { }

    public enum NotReadReason { TIME_LIMIT, UNKNOWN_MARKET, CANDLES_UNAVAILABLE, OLD_DATA }

    public record NotRead(UUID marketId, String symbol, NotReadReason reason) { }
}
