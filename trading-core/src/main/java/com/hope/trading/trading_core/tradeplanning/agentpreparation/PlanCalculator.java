package com.hope.trading.trading_core.tradeplanning.agentpreparation;

import com.hope.trading.trading_core.agent.operation.application.AgentOperationException;
import com.hope.trading.trading_core.market_data.dto.MarketResponse;
import com.hope.trading.trading_core.market_data.service.InstrumentFinancialContractMapper;
import com.hope.trading.trading_core.market_data.service.MarketService;
import com.hope.trading.trading_core.market_data.valuation.MarketValuationPort;
import com.hope.trading.trading_core.market_data.valuation.ReadOnlyMarketValuationPort;
import com.hope.trading.trading_core.risk.application.CfdRiskProjectionService;
import com.hope.trading.trading_core.risk.application.CfdRiskProjectionService.Proposed;
import com.hope.trading.trading_core.risk.application.PositionLimitsService;
import com.hope.trading.trading_core.risk.application.RiskEvaluationException;
import com.hope.trading.trading_core.shared.domain.model.InstrumentFinancialContract;
import com.hope.trading.trading_core.shared.domain.model.InstrumentProductType;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.Direction;
import com.hope.trading.trading_core.tradeplanning.agentpreparation.AgentPlanPreparationDtos.EntryType;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The price, the risk and the limits of a plan that does not exist yet. The preparation of a plan (ADR-105)
 * and the comparison of its possible sizes (Story 0287) use it, so that both give the same values.
 */
@Service
public class PlanCalculator {
    private static final String PROPOSED = "proposed";

    private final MarketService markets;
    private final InstrumentFinancialContractMapper contracts;
    private final ReadOnlyMarketValuationPort valuation;
    private final MarketValuationPort priceAcquisition;
    private final CfdRiskProjectionService cfdRisk;
    private final PositionLimitsService positionLimits;
    private final Clock clock;

    public PlanCalculator(MarketService markets, InstrumentFinancialContractMapper contracts,
                          ReadOnlyMarketValuationPort valuation, MarketValuationPort priceAcquisition,
                          CfdRiskProjectionService cfdRisk, PositionLimitsService positionLimits, Clock clock) {
        this.markets = markets;
        this.contracts = contracts;
        this.valuation = valuation;
        this.priceAcquisition = priceAcquisition;
        this.cfdRisk = cfdRisk;
        this.positionLimits = positionLimits;
        this.clock = clock;
    }

    /** A market that can be traded now, with its contract. */
    record Terms(MarketResponse market, InstrumentFinancialContract contract) {
    }

    static void requireEntry(EntryType type, BigDecimal entryPrice) {
        if (type == EntryType.LIMIT && entryPrice == null) throw failure(422, "ENTRY_PRICE_REQUIRED");
        if (type == EntryType.MARKET && entryPrice != null) throw failure(422, "MARKET_ENTRY_PRICE_FORBIDDEN");
    }

    Terms terms(UUID marketId) {
        List<MarketResponse> known;
        try {
            known = markets.findAll();
        } catch (RuntimeException unavailable) {
            throw failure(503, "MARKET_DATA_UNAVAILABLE");
        }
        MarketResponse market = known.stream().filter(candidate -> marketId.equals(candidate.getMarketId()))
                .findFirst().orElseThrow(() -> failure(404, "MARKET_NOT_FOUND"));
        if (market.getProductType() != InstrumentProductType.CFD || market.getProvider() == null) {
            throw failure(422, "MARKET_NOT_SUPPORTED");
        }
        if (market.getMarketState() == null || !market.getMarketState().isTradable()) {
            throw failure(422, "MARKET_NOT_TRADABLE");
        }
        try {
            return new Terms(market, contracts.fromMarket(market));
        } catch (IllegalStateException | IllegalArgumentException | NullPointerException incomplete) {
            throw failure(422, "MARKET_CONTRACT_UNAVAILABLE");
        }
    }

    /** Reads the current price. {@code limitPrice} is null for a market order. */
    Measure measure(Terms terms, Direction direction, BigDecimal limitPrice, String currency) {
        MarketValuationPort.Snapshot snapshot = snapshot(terms.market(), direction, currency);
        MarketValuationPort.Fact price = recentPrice(snapshot)
                .orElseThrow(() -> failure(422, "RECENT_PRICE_UNAVAILABLE"));
        return new Measure(terms.contract(), direction, limitPrice, price, snapshot.sourceVersion(), currency);
    }

    PositionLimitsService.PositionLimits limits(UUID tradingAccountId, UUID ownerId) {
        try {
            return positionLimits.of(tradingAccountId, ownerId);
        } catch (RiskEvaluationException unavailable) {
            throw failure(unavailable.status(), unavailable.code());
        }
    }

    /**
     * Reads the prices Trading OS already has. Without a recent one, for example after a restart, it asks the
     * provider once, with the same age limit and deadline as the official risk evaluation.
     */
    private MarketValuationPort.Snapshot snapshot(MarketResponse market, Direction direction, String currency) {
        List<MarketValuationPort.Instrument> instruments = List.of(new MarketValuationPort.Instrument(PROPOSED,
                market.getSymbol(), direction == Direction.LONG
                ? MarketValuationPort.PriceUse.CONSERVATIVE_BUY : MarketValuationPort.PriceUse.CONSERVATIVE_SELL,
                market.getProvider().name(), market.getProductType().name()));
        MarketValuationPort.Snapshot known;
        try {
            known = valuation.valueReadOnly(currency, clock.instant(), instruments, List.of(),
                    MarketValuationPort.FreshnessRequirement.t0());
        } catch (RuntimeException unavailable) {
            throw failure(503, "MARKET_DATA_UNAVAILABLE");
        }
        if (recentPrice(known).isPresent()) return known;
        try {
            return priceAcquisition.value(currency, clock.instant(), instruments, List.of(),
                    MarketValuationPort.FreshnessRequirement.t0());
        } catch (RuntimeException notAcquired) {
            throw failure(422, "RECENT_PRICE_UNAVAILABLE");
        }
    }

    private static Optional<MarketValuationPort.Fact> recentPrice(MarketValuationPort.Snapshot snapshot) {
        return snapshot.facts().stream().filter(fact -> PROPOSED.equals(fact.id())
                && "AVAILABLE".equals(fact.status()) && fact.sourcePrice() != null).findFirst();
    }

    private static AgentOperationException failure(int status, String code) {
        return new AgentOperationException(status, code);
    }

    /** One entry on one market, at one price. */
    final class Measure {
        private final InstrumentFinancialContract contract;
        private final Direction direction;
        private final BigDecimal limitPrice;
        private final MarketValuationPort.Fact price;
        private final long sourceVersion;
        private final String currency;

        private Measure(InstrumentFinancialContract contract, Direction direction, BigDecimal limitPrice,
                        MarketValuationPort.Fact price, long sourceVersion, String currency) {
            this.contract = contract;
            this.direction = direction;
            this.limitPrice = limitPrice;
            this.price = price;
            this.sourceVersion = sourceVersion;
            this.currency = currency;
        }

        /** A limit order is measured from its own price, a market order from the current one. */
        BigDecimal entryPrice() {
            return limitPrice == null ? price.sourcePrice() : limitPrice;
        }

        BigDecimal marketPrice() {
            return price.sourcePrice();
        }

        Instant marketPriceAt() {
            return price.sourceEffectiveAt();
        }

        void requireStopSide(BigDecimal stopLoss) {
            if (stopLoss.compareTo(entryPrice()) != -gainSide()) throw failure(422, "STOP_LOSS_ON_WRONG_SIDE");
        }

        void requireTargetSide(BigDecimal target) {
            if (target.compareTo(entryPrice()) != gainSide()) throw failure(422, "TAKE_PROFIT_ON_WRONG_SIDE");
        }

        void requirePrecision(BigDecimal value) {
            if (value.stripTrailingZeros().scale() > contract.pricePrecision()) {
                throw failure(422, "PRICE_PRECISION_NOT_ALLOWED");
            }
        }

        RiskAmountSizing sizing(BigDecimal stopLoss) {
            return new RiskAmountSizing(contract,
                    proposed(direction, RiskAmountSizing.smallestQuantity(contract), stopLoss), currency);
        }

        /** Rounded up, so that the trader never reads less than the calculated loss. */
        BigDecimal plannedRisk(BigDecimal quantity, BigDecimal stopLoss) {
            return proposed(direction, quantity, stopLoss).stopRisk().amount().setScale(2, RoundingMode.CEILING);
        }

        BigDecimal value(BigDecimal quantity, BigDecimal stopLoss) {
            return proposed(direction, quantity, stopLoss).notional().amount().setScale(2, RoundingMode.CEILING);
        }

        /** What the opposite position would lose there. Rounded down, never more than the calculated gain. */
        BigDecimal gain(BigDecimal quantity, BigDecimal target) {
            return proposed(direction == Direction.LONG ? Direction.SHORT : Direction.LONG, quantity, target)
                    .stopRisk().amount().setScale(2, RoundingMode.DOWN);
        }

        private int gainSide() {
            return direction == Direction.LONG ? 1 : -1;
        }

        private Proposed proposed(Direction side, BigDecimal quantity, BigDecimal stopLoss) {
            try {
                return cfdRisk.projectProposed(contract, side == Direction.LONG ? quantity : quantity.negate(),
                        limitPrice, stopLoss, null, price, sourceVersion, currency);
            } catch (IllegalArgumentException incomplete) {
                throw failure(422, "PLANNED_RISK_UNAVAILABLE");
            }
        }
    }
}
