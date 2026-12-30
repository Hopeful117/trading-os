package com.hope.trading.risk;

import com.hope.trading.risk.domain.*;
import com.hope.trading.risk.metric.*;
import com.hope.trading.risk.snapshot.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.*;

import static com.hope.trading.risk.RiskFixture.*;
import static com.hope.trading.risk.domain.RiskTypes.*;
import static org.junit.jupiter.api.Assertions.*;

class MetricAndProjectionTest {
    private final AccountSnapshot account = new AccountSnapshot(
        ACCOUNT_ID, 1, NOW, usd("10000"), usd("9800"), usd("500"),
            java.util.Optional.of(usd("10000")),
             new DailyRiskBaseline(usd("10000"), NOW, "TEST", Map.of()), Optional.of(usd("-100")));
    private final ProjectionEngine engine = new ProjectionEngine();

    @Test void computesEveryObservedMetric() {
        var metrics = new ObservedMetricsCalculator().calculate(account);
        assertEquals(new BigDecimal("-200"), metrics.floatingPnl().amount());
        assertEquals(new BigDecimal("-100"), metrics.closedPnl().orElseThrow().amount());
        assertEquals(new BigDecimal("9300"), metrics.freeMargin().orElseThrow().amount());
    }

    @Test void countsTheDailyLossFromTheDayStartAndDividesItByTheLimitBasis() {
        // FTMO example: 102,000 at midnight and a limit of 5% of 100,000 give a floor of 97,000.
        AccountSnapshot ftmo = new AccountSnapshot(ACCOUNT_ID, 1, NOW, usd("102000"), usd("97000"), usd("0"),
                Optional.of(usd("100000")),
                new DailyRiskBaseline(usd("102000"), NOW, "TEST", Map.of(), usd("100000")), Optional.empty());

        var metrics = new DerivedMetricsCalculator().calculate(ftmo,
                new ObservedMetricsCalculator().calculate(ftmo), engine.project(ftmo, emptyPortfolio(), null), null,
                new Ratio(new BigDecimal("0.01")));

        assertRatio(metrics.dailyDrawdownRatio(), "0.05");
        assertThrows(IllegalArgumentException.class,
                () -> new DailyRiskBaseline(usd("102000"), NOW, "TEST", Map.of(), usd("0")));
    }

    @Test void preservesUnavailableDailyClosedPnlWithoutTurningItIntoZero() {
        AccountSnapshot unavailable = new AccountSnapshot(
                ACCOUNT_ID, 1, NOW, usd("10000"), usd("9800"), usd("500"),
                Optional.of(usd("10000")),
                new DailyRiskBaseline(usd("10000"), NOW, "TEST", Map.of()), Optional.empty());

        var metrics = new ObservedMetricsCalculator().calculate(unavailable);

        assertTrue(metrics.closedPnl().isEmpty());
    }

    @Test void preservesAuthoritativeZeroDailyClosedPnlAsAvailable() {
        AccountSnapshot zero = new AccountSnapshot(
                ACCOUNT_ID, 1, NOW, usd("10000"), usd("9800"), usd("500"),
                Optional.of(usd("10000")),
                new DailyRiskBaseline(usd("10000"), NOW, "TEST", Map.of()),
                Optional.of(usd("0")));

        assertEquals(0, zero.dailyClosedPnl().orElseThrow().amount().signum());
    }

    @Test void opensAndIncreasesLongPosition() {
        var opened = engine.project(account, emptyPortfolio(), trade(
                TradeDirection.LONG, "10", "2000", "100", "200"));
        assertPosition(opened, "10", "2000");
        assertMoney(opened.drawdown(), "300");
        var increased = engine.project(account, portfolio("10", "1000", "50", "100"),
                trade(TradeDirection.LONG, "5", "500", "25", "50"));
        assertPosition(increased, "15", "1500");
    }

    @Test void opensAndIncreasesShortPosition() {
        var opened = engine.project(account, emptyPortfolio(), trade(
                TradeDirection.SHORT, "10", "2000", "100", "200"));
        assertPosition(opened, "-10", "2000");
        var increased = engine.project(account, portfolio("-10", "1000", "50", "100"),
                trade(TradeDirection.SHORT, "5", "500", "25", "50"));
        assertPosition(increased, "-15", "1500");
    }

    @Test void reducesAnOppositePositionProportionally() {
        var projected = engine.project(account,
                portfolio("10", "1000", "100", "200"),
                trade(TradeDirection.SHORT, "4", "400", "40", "80"));
        assertPosition(projected, "6", "600");
        assertMoney(projected.portfolioHeat(), "60");
        assertMoney(projected.margin().orElseThrow(), "420");
    }

    @Test void closesAnOppositePosition() {
        var projected = engine.project(account,
                portfolio("10", "1000", "100", "200"),
                trade(TradeDirection.SHORT, "10", "1000", "100", "200"));
        assertTrue(projected.portfolioState().positions().isEmpty());
        assertMoney(projected.exposure(), "0");
        assertMoney(projected.margin().orElseThrow(), "300");
    }

    @Test void crossesThroughZeroAndOpensOppositeRemainder() {
        var projected = engine.project(account,
                portfolio("10", "1000", "100", "200"),
                trade(TradeDirection.SHORT, "15", "1500", "150", "300"));
        assertPosition(projected, "-5", "500.0000000000000000000000000000000");
        assertMoney(projected.portfolioHeat(), "50.00000000000000000000000000000000");
        assertMoney(projected.margin().orElseThrow(), "400.0000000000000000000000000000000");
    }

    @Test void netsExistingOppositePositionsButKeepsTheirStoredExposureAdditive() {
        var projected = engine.project(account, portfolio(
                position("EURUSD", "10", "1000", "100", "200"),
                position("EURUSD", "-4", "400", "40", "80")), null);

        assertPosition(projected, "6", "1400");
        assertMoney(projected.exposure(), "1400");
    }

    @Test void sumsExposureAcrossInstruments() {
        var projected = engine.project(account, portfolio(
                position("EURUSD", "10", "1000", "100", "200"),
                position("GBPUSD", "5", "750", "75", "150")), null);

        assertEquals(2, projected.portfolioState().positions().size());
        assertMoney(projected.exposure(), "1750");
    }

    @Test void calculatesAllRatiosBeforeRulesRun() {
        var observed = new ObservedMetricsCalculator().calculate(account);
        var trade = trade(TradeDirection.LONG, "10", "2000", "100", "200");
        var projected = engine.project(account, emptyPortfolio(), trade);
        var derived = new DerivedMetricsCalculator().calculate(
                account, observed, projected, trade,
                new Ratio(new BigDecimal("0.02")));
        assertRatio(derived.positionRiskRatio(), "0.01");
        assertRatio(derived.exposureRatio(),
                "0.2040816326530612244897959183673469");
        assertRatio(derived.dailyDrawdownRatio(), "0.03");
        assertMoney(derived.remainingRisk(), "100");
    }

    @Test void projectedLossUsesProfitCushionAboveTheReferenceBalance() {
        AccountSnapshot profitable = new AccountSnapshot(
                ACCOUNT_ID, 1, NOW, usd("10000"), usd("10010"), usd("500"),
                Optional.of(usd("10000")),
                 new DailyRiskBaseline(usd("10000"), NOW, "TEST", Map.of()), Optional.of(usd("0")));

        ProjectedMetrics projected = engine.project(profitable, emptyPortfolio(),
                trade(TradeDirection.LONG, "1", "100", "15", "1"));

        assertMoney(projected.drawdown(), "5");
        assertMoney(projected.totalDrawdown().orElseThrow(), "5");
    }

    @Test void preservesUnprotectedStatusThroughPortfolioProjection() {
        var position = new PositionSnapshot(UUID.randomUUID(), "EURUSD", BigDecimal.TEN,
                usd("1000"), Optional.empty(), usd("100"), ProtectionStatus.UNPROTECTED);
        var projected = engine.project(account,
                new PortfolioSnapshot(UUID.randomUUID(), 1, NOW, List.of(position)), null);

        assertEquals(ProtectionStatus.UNPROTECTED,
                projected.portfolioState().positions().getFirst().protectionStatus());
        assertTrue(projected.portfolioState().positions().getFirst().lossAtStop().isEmpty());
        assertMoney(projected.portfolioHeat(), "0");
    }

    @Test void combinesUnprotectedExistingPositionWithProtectedIncreaseAsPartial() {
        var position = new PositionSnapshot(UUID.randomUUID(), "EURUSD", BigDecimal.TEN,
                usd("1000"), Optional.empty(), usd("100"), ProtectionStatus.UNPROTECTED);
        var projected = engine.project(account,
                new PortfolioSnapshot(UUID.randomUUID(), 1, NOW, List.of(position)),
                trade(TradeDirection.LONG, "5", "500", "25", "50"));

        assertEquals(ProtectionStatus.PARTIALLY_PROTECTED,
                projected.portfolioState().positions().getFirst().protectionStatus());
    }

    private PortfolioSnapshot emptyPortfolio() {
        return new PortfolioSnapshot(UUID.randomUUID(), 1, NOW, List.of());
    }
    private PortfolioSnapshot portfolio(String quantity, String exposure,
                                        String loss, String margin) {
        return portfolio(position("EURUSD", quantity, exposure, loss, margin));
    }
    private PortfolioSnapshot portfolio(PositionSnapshot... positions) {
        return new PortfolioSnapshot(UUID.randomUUID(), 1, NOW, List.of(positions));
    }
    private PositionSnapshot position(String instrument, String quantity, String exposure,
                                      String loss, String margin) {
        return new PositionSnapshot(UUID.randomUUID(), instrument,
                new BigDecimal(quantity), usd(exposure), usd(loss), usd(margin));
    }
    private ProposedTrade trade(TradeDirection direction, String quantity,
                                String notional, String loss, String margin) {
        return new ProposedTrade(UUID.randomUUID(), 1, "EURUSD", direction,
                new BigDecimal(quantity), usd(notional), usd(loss), usd(margin));
    }
    private void assertPosition(ProjectedMetrics metrics, String quantity,
                                String exposure) {
        assertEquals(1, metrics.portfolioState().positions().size());
        var position = metrics.portfolioState().positions().getFirst();
        assertEquals(0, new BigDecimal(quantity).compareTo(position.signedQuantity()));
        assertMoney(position.exposure(), exposure);
    }
    private void assertMoney(Money actual, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual.amount()));
    }
    private void assertRatio(Ratio actual, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual.value()));
    }
}
