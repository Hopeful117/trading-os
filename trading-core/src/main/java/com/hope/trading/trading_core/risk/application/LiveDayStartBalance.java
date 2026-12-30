package com.hope.trading.trading_core.risk.application;

import com.hope.trading.trading_core.challenge.domain.ChallengeInstance;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider;
import com.hope.trading.trading_core.risk.application.port.RiskFactsProvider.DealAvailability;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Balance of a broker account at the start of the risk day. The broker gives the balance after each closed
 * trade, so it stays exact when the first reading of the day comes after some trades were closed.
 */
final class LiveDayStartBalance {
    /** The broker snapshot holds the deals of the last seven days. */
    static final Duration DEAL_HISTORY = Duration.ofDays(7);

    private LiveDayStartBalance() { }

    static Optional<BigDecimal> resolve(RiskFactsProvider.Snapshot snapshot, ChallengeInstance challenge,
                                        RiskDay day, BigDecimal currentBalance) {
        if (snapshot.dealAvailability() != DealAvailability.AVAILABLE_EMPTY
                && snapshot.dealAvailability() != DealAvailability.AVAILABLE_NON_EMPTY) return Optional.empty();
        List<RiskFactsProvider.ClosedTrade> closes = snapshot.closedTrades().stream()
                .filter(RiskFactsProvider.ClosedTrade::closesPosition).toList();
        if (closes.stream().anyMatch(close -> close.closedAt() == null)) return Optional.empty();
        if (closes.stream().noneMatch(close -> !close.closedAt().isBefore(day.startsAt()))) {
            return Optional.of(currentBalance);
        }
        Optional<RiskFactsProvider.ClosedTrade> lastBefore = closes.stream()
                .filter(close -> close.closedAt().isBefore(day.startsAt()))
                .max(Comparator.comparing(RiskFactsProvider.ClosedTrade::closedAt));
        if (lastBefore.isPresent()) return lastBefore.map(RiskFactsProvider.ClosedTrade::balanceAfter);
        // Nothing was closed since the evaluation started: the account still had its initial capital.
        boolean historyCoversEvaluation = challenge.evaluationStartedOn() != null
                && !challenge.evaluationStartsAt().isBefore(snapshot.observedAt().minus(DEAL_HISTORY));
        return historyCoversEvaluation ? Optional.of(challenge.startingCapital()) : Optional.empty();
    }
}
