package com.hope.trading.market_intelligence.application.watch;

import com.hope.trading.market_intelligence.application.reading.MarketComparison.Situation;
import com.hope.trading.market_intelligence.application.reading.MarketComparison.SituationType;
import com.hope.trading.market_intelligence.domain.trendcontext.SwingType;
import com.hope.trading.market_intelligence.domain.trendcontext.TrendDirection;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * One situation, from its appearance to its end. It appeared between {@code absentAt} and {@code appearedAt}, and
 * ended between {@code lastSeenAt} and {@code endedAt}. A starting point was already there at the first reading.
 */
public record WatchedSituation(
        UUID situationId, UUID marketId, String identity, SituationType type, List<String> intervals,
        TrendDirection direction, BigDecimal levelPrice, SwingType levelType, Instant levelAt, BigDecimal price,
        boolean startingPoint, Instant absentAt, Instant appearedAt, Instant lastSeenAt, Instant endedAt
) {
    static WatchedSituation appeared(UUID marketId, Situation situation, BigDecimal price, Instant absentAt,
                                     Instant now) {
        var level = situation.level();
        return new WatchedSituation(UUID.randomUUID(), marketId, identity(situation), situation.type(),
                situation.intervals(), situation.direction(), level == null ? null : level.price(),
                level == null ? null : level.type(), level == null ? null : level.at(), price,
                absentAt == null, absentAt, now, now, null);
    }

    /** Another direction or another level is another situation. The distance changes with the price: it is left out. */
    static String identity(Situation situation) {
        var level = situation.level();
        return situation.type() + "|" + String.join(",", situation.intervals()) + "|" + situation.direction()
                + (level == null ? "" : "|" + level.price().stripTrailingZeros().toPlainString() + "|" + level.type()
                + "|" + level.at());
    }

    WatchedSituation seen(Instant now) {
        return with(now, null);
    }

    WatchedSituation ended(Instant now) {
        return with(lastSeenAt, now);
    }

    private WatchedSituation with(Instant lastSeen, Instant ended) {
        return new WatchedSituation(situationId, marketId, identity, type, intervals, direction, levelPrice, levelType,
                levelAt, price, startingPoint, absentAt, appearedAt, lastSeen, ended);
    }
}
