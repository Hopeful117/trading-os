package com.hope.trading.broker_service.broker.domain.model;

import com.hope.trading.broker_service.connection.domain.BrokerProviderId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

public final class BrokerModels {
    private BrokerModels() {}

    private static final String INSTRUMENT = "instrument";

    public enum Side { BUY, SELL }
    public enum OrderType { MARKET, LIMIT }
    public enum OrderStatus { ACKNOWLEDGED, OPEN, PARTIALLY_FILLED, FILLED, CANCELLED, REJECTED, UNKNOWN }
    public enum SnapshotCompleteness { COMPLETE, INCOMPLETE }
    public enum SnapshotFreshness { FRESH, STALE, UNKNOWN }
    public enum EquityProvenance { BROKER_REPORTED, BROKER_DERIVED, UNAVAILABLE }
    public enum EquityAvailability { AVAILABLE, UNAVAILABLE }

    public record EquityFact(BigDecimal value, String currency, EquityProvenance provenance,
                             EquityAvailability availability, Instant observedAt, Instant capturedAt,
                             boolean fresh, boolean complete, boolean coherent, String source,
                             String resolutionMethod, List<String> reasons) {
        public EquityFact {
            provenance = Objects.requireNonNull(provenance, "equity provenance is required");
            availability = Objects.requireNonNull(availability, "equity availability is required");
            reasons = List.copyOf(reasons == null ? List.of() : reasons);
            if (availability == EquityAvailability.UNAVAILABLE) {
                if (value != null || currency != null || provenance != EquityProvenance.UNAVAILABLE) {
                    throw new IllegalArgumentException("unavailable equity cannot contain a usable value");
                }
            } else if (value == null || value.signum() < 0 || currency == null || currency.isBlank()
                    || provenance == EquityProvenance.UNAVAILABLE || observedAt == null || capturedAt == null
                    || source == null || source.isBlank() || resolutionMethod == null || resolutionMethod.isBlank()) {
                throw new IllegalArgumentException("available equity facts are incomplete");
            }
        }

        public static EquityFact unavailable(String reason) {
            return unavailable(reason == null || reason.isBlank() ? List.of("EQUITY_UNAVAILABLE") : List.of(reason));
        }

        public static EquityFact unavailable(List<String> reasons) {
            return new EquityFact(null, null, EquityProvenance.UNAVAILABLE, EquityAvailability.UNAVAILABLE,
                    null, null, false, false, false, "UNKNOWN", "UNAVAILABLE",
                    reasons == null || reasons.isEmpty() ? List.of("EQUITY_UNAVAILABLE") : reasons);
        }
    }

    public record TechnicalCapabilities(UUID brokerAccountId, String provider, String instrument, long sourceVersion,
            Instant observedAt, List<OrderType> supportedOrderTypes,
            List<BigDecimal> supportedBuyLeverageLevels,
            List<BigDecimal> supportedSellLeverageLevels) {
            public TechnicalCapabilities {
            Objects.requireNonNull(brokerAccountId);
            provider = required(provider, "provider");
            instrument = required(instrument, INSTRUMENT);
            if (sourceVersion < 1) throw new IllegalArgumentException("sourceVersion must be positive");
            Objects.requireNonNull(observedAt);
            supportedOrderTypes = List.copyOf(supportedOrderTypes);
            supportedBuyLeverageLevels = validateLeverageLevels(supportedBuyLeverageLevels);
            supportedSellLeverageLevels = validateLeverageLevels(supportedSellLeverageLevels);
        }

        private static List<BigDecimal> validateLeverageLevels(List<BigDecimal> levels) {
            return levels.stream()
                    .map(level -> {
                        level = Objects.requireNonNull(level);
                        if (level.signum() <= 0) throw new IllegalArgumentException("leverage must be positive");
                        return level;
                    }).sorted().toList();
        }
    }

    public record MarginPreviewRequest(UUID brokerAccountId, String instrument, Side side,
            BigDecimal quantity, BigDecimal price, BigDecimal leverage) {
        public MarginPreviewRequest {
            Objects.requireNonNull(brokerAccountId);
            instrument = required(instrument, INSTRUMENT);
            Objects.requireNonNull(side);
            if (Objects.requireNonNull(quantity).signum() <= 0) throw new IllegalArgumentException("quantity must be positive");
            if (Objects.requireNonNull(price).signum() <= 0) throw new IllegalArgumentException("price must be positive");
            if (leverage != null && leverage.signum() <= 0) throw new IllegalArgumentException("leverage must be positive");
        }
    }

    public record MarginPreview(UUID brokerAccountId, String instrument, BigDecimal amount,
            String currency, String sourceId, long sourceVersion, Instant observedAt) {
        public MarginPreview {
            Objects.requireNonNull(brokerAccountId);
            instrument = required(instrument, INSTRUMENT);
            if (Objects.requireNonNull(amount).signum() <= 0) throw new IllegalArgumentException("amount must be positive");
            currency = required(currency, "currency");
            sourceId = required(sourceId, "sourceId");
            if (sourceVersion < 1) throw new IllegalArgumentException("sourceVersion must be positive");
            Objects.requireNonNull(observedAt);
        }
    }

    public record ExecutionRequest(UUID executionIntentId, UUID executionAttemptId,
             String idempotencyKey, UUID brokerAccountId, String instrument, Side side,
             OrderType orderType, BigDecimal quantity, BigDecimal limitPrice,
             BigDecimal stopLossPrice, List<BigDecimal> takeProfitPrices,
             BigDecimal referencePrice, String marketTradingStatus, Boolean marketTradable,
             Instant marketStateUpdatedAt) {
        public ExecutionRequest(UUID executionIntentId, UUID executionAttemptId,
                String idempotencyKey, UUID brokerAccountId, String instrument, Side side,
                OrderType orderType, BigDecimal quantity, BigDecimal limitPrice,
                BigDecimal stopLossPrice, List<BigDecimal> takeProfitPrices,
                BigDecimal referencePrice) {
            this(executionIntentId, executionAttemptId, idempotencyKey, brokerAccountId, instrument, side,
                    orderType, quantity, limitPrice, stopLossPrice, takeProfitPrices, referencePrice,
                    null, null, null);
        }
        public ExecutionRequest(UUID executionIntentId, UUID executionAttemptId,
                String idempotencyKey, UUID brokerAccountId, String instrument, Side side,
                OrderType orderType, BigDecimal quantity, BigDecimal limitPrice,
                BigDecimal stopLossPrice, String marketTradingStatus, Boolean marketTradable,
                Instant marketStateUpdatedAt) {
            this(executionIntentId, executionAttemptId, idempotencyKey, brokerAccountId, instrument, side,
                    orderType, quantity, limitPrice, stopLossPrice, List.of(), null,
                    marketTradingStatus, marketTradable, marketStateUpdatedAt);
        }
        public ExecutionRequest(UUID executionIntentId, UUID executionAttemptId,
                String idempotencyKey, UUID brokerAccountId, String instrument, Side side,
                OrderType orderType, BigDecimal quantity, BigDecimal limitPrice) {
            this(executionIntentId, executionAttemptId, idempotencyKey, brokerAccountId,
                    instrument, side, orderType, quantity, limitPrice, null, List.of(), null);
        }
        public ExecutionRequest(UUID executionIntentId, UUID executionAttemptId,
                String idempotencyKey, UUID brokerAccountId, String instrument, Side side,
                OrderType orderType, BigDecimal quantity, BigDecimal limitPrice,
                BigDecimal stopLossPrice) {
            this(executionIntentId, executionAttemptId, idempotencyKey, brokerAccountId,
                    instrument, side, orderType, quantity, limitPrice, stopLossPrice, List.of(), null);
        }
        public ExecutionRequest(UUID executionIntentId, UUID executionAttemptId,
                String idempotencyKey, UUID brokerAccountId, String instrument, Side side,
                OrderType orderType, BigDecimal quantity, BigDecimal limitPrice,
                BigDecimal stopLossPrice, List<BigDecimal> takeProfitPrices) {
            this(executionIntentId, executionAttemptId, idempotencyKey, brokerAccountId,
                    instrument, side, orderType, quantity, limitPrice, stopLossPrice,
                    takeProfitPrices, null);
        }
        public ExecutionRequest {
            Objects.requireNonNull(executionIntentId); Objects.requireNonNull(executionAttemptId);
            idempotencyKey = required(idempotencyKey, "idempotencyKey");
            Objects.requireNonNull(brokerAccountId); instrument = required(instrument, INSTRUMENT);
            Objects.requireNonNull(side); Objects.requireNonNull(orderType);
            if (Objects.requireNonNull(quantity).signum() <= 0) throw new IllegalArgumentException("quantity must be positive");
            if (orderType == OrderType.LIMIT && (limitPrice == null || limitPrice.signum() <= 0))
                throw new IllegalArgumentException("limitPrice is required for a limit order");
            if (stopLossPrice != null && stopLossPrice.signum() <= 0)
                throw new IllegalArgumentException("stopLossPrice must be positive");
            takeProfitPrices = List.copyOf(takeProfitPrices == null ? List.of() : takeProfitPrices);
            if (takeProfitPrices.stream().anyMatch(price -> price == null || price.signum() <= 0))
                throw new IllegalArgumentException("takeProfitPrices must be positive");
            if (referencePrice != null && referencePrice.signum() <= 0)
                throw new IllegalArgumentException("referencePrice must be positive");
        }
    }
    public sealed interface ExecutionResult permits Acknowledged, Rejected, Unknown {}
    public record Acknowledged(String externalOrderId, String correlationId) implements ExecutionResult {
        public Acknowledged { externalOrderId=required(externalOrderId,"externalOrderId"); correlationId=required(correlationId,"correlationId"); }
    }
    public record Rejected(String externalOrderId, String reasonCode) implements ExecutionResult {
        public Rejected { reasonCode=required(reasonCode,"reasonCode"); }
    }
    public record Unknown(String reasonCode) implements ExecutionResult {
        public Unknown { reasonCode=required(reasonCode,"reasonCode"); }
    }
    public record ReconciliationRequest(UUID executionIntentId, UUID executionAttemptId,
            String idempotencyKey, UUID brokerAccountId) {
        public ReconciliationRequest { Objects.requireNonNull(executionIntentId); Objects.requireNonNull(executionAttemptId); idempotencyKey=required(idempotencyKey,"idempotencyKey"); Objects.requireNonNull(brokerAccountId); }
    }
    public sealed interface ReconciliationResult permits ReconciledOrder, ConfirmedAbsent, Inconsistent {}
    public record ReconciledOrder(String externalOrderId, String correlationId, OrderStatus status) implements ReconciliationResult {
        public ReconciledOrder { externalOrderId=required(externalOrderId,"externalOrderId"); correlationId=required(correlationId,"correlationId"); Objects.requireNonNull(status); }
    }
    public record ConfirmedAbsent() implements ReconciliationResult {}
    public record Inconsistent(String reasonCode) implements ReconciliationResult { public Inconsistent { reasonCode=required(reasonCode,"reasonCode"); } }
    public record AccountSnapshot(UUID brokerAccountId, java.util.Map<String,BigDecimal> balances, Instant observedAt) {
        public AccountSnapshot { Objects.requireNonNull(brokerAccountId); balances=java.util.Map.copyOf(balances); Objects.requireNonNull(observedAt); }
    }
    public record BrokerAccountSnapshotV2(UUID brokerAccountId, UUID providerRegistrationReference,
                                           String externalAccountId,
                                           java.util.Map<String,BigDecimal> balances,
                                           java.util.List<PositionSnapshot> positions,
                                           Instant observedAt,
                                           AccountFacts account,
                                           java.util.List<OrderSnapshot> orders,
                                           java.util.List<ClosedTrade> deals,
                                           java.util.List<PositionPnlSnapshot> positionPnls,
                                            SnapshotCollectionAvailability positionAvailability,
                                            SnapshotCollectionAvailability orderAvailability,
                                            SnapshotCollectionAvailability pnlAvailability,
                                           SnapshotCollectionAvailability dealAvailability,
                                            boolean pnlComplete,
                                           SnapshotCompleteness completeness,
                                           SnapshotFreshness freshness,
                                           Instant observationStartedAt,
                                           Instant completedAt,
                                           java.util.List<String> unavailabilityReasons) {
        public BrokerAccountSnapshotV2 {
            Objects.requireNonNull(brokerAccountId);
            Objects.requireNonNull(providerRegistrationReference);
            balances = java.util.Map.copyOf(balances);
            positions = java.util.List.copyOf(positions);
            Objects.requireNonNull(observedAt);
            orders = java.util.List.copyOf(orders);
            deals = java.util.List.copyOf(deals);
            positionPnls = java.util.List.copyOf(positionPnls);
            Objects.requireNonNull(positionAvailability);
            Objects.requireNonNull(orderAvailability);
            Objects.requireNonNull(pnlAvailability);
            Objects.requireNonNull(dealAvailability);
            validateCollection(positionAvailability, positions, "positions");
            validateCollection(orderAvailability, orders, "orders");
            validateCollection(pnlAvailability, positionPnls, "positionPnls");
            validateCollection(dealAvailability, deals, "deals");
            if (pnlComplete && pnlAvailability == SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT) {
                throw new IllegalArgumentException("complete PnL cannot be unavailable");
            }
            Objects.requireNonNull(completeness);
            Objects.requireNonNull(freshness);
            Objects.requireNonNull(observationStartedAt);
            Objects.requireNonNull(completedAt);
            unavailabilityReasons = List.copyOf(new java.util.LinkedHashSet<>(unavailabilityReasons));
        }

        public BrokerAccountSnapshotV2(UUID brokerAccountId, UUID providerRegistrationReference,
                                       String externalAccountId,
                                        java.util.Map<String,BigDecimal> balances,
                                        java.util.List<PositionSnapshot> positions,
                                        Instant observedAt) {
            this(brokerAccountId, providerRegistrationReference, externalAccountId, balances, positions,
                    observedAt, null, List.of(), List.of(), List.of(),
                    collectionAvailability(positions), SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT,
                    SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT,
                    SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT, false,
                    SnapshotCompleteness.COMPLETE,
                    SnapshotFreshness.FRESH, observedAt, observedAt, List.of());
        }

        public BrokerAccountSnapshotV2(UUID brokerAccountId, UUID providerRegistrationReference,
                                       String externalAccountId,
                                       java.util.Map<String,BigDecimal> balances,
                                       java.util.List<PositionSnapshot> positions,
                                       Instant observedAt,
                                       AccountFacts account,
                                       java.util.List<OrderSnapshot> orders,
                                       java.util.List<ClosedTrade> deals,
                                       SnapshotCompleteness completeness,
                                       SnapshotFreshness freshness,
                                       Instant observationStartedAt,
                                       Instant completedAt,
                                       java.util.List<String> unavailabilityReasons) {
            this(brokerAccountId, providerRegistrationReference, externalAccountId, balances, positions, observedAt,
                    account, orders, deals, List.of(), collectionAvailability(positions),
                    collectionAvailability(orders), collectionAvailability(deals), false,
                    completeness, freshness, observationStartedAt, completedAt, unavailabilityReasons);
        }

        public BrokerAccountSnapshotV2(UUID brokerAccountId, UUID providerRegistrationReference,
                                       String externalAccountId, java.util.Map<String,BigDecimal> balances,
                                       java.util.List<PositionSnapshot> positions, Instant observedAt,
                                       AccountFacts account, java.util.List<OrderSnapshot> orders,
                                       java.util.List<ClosedTrade> deals, java.util.List<PositionPnlSnapshot> positionPnls,
                                       SnapshotCollectionAvailability positionAvailability,
                                       SnapshotCollectionAvailability orderAvailability,
                                       SnapshotCollectionAvailability pnlAvailability, boolean pnlComplete,
                                       SnapshotCompleteness completeness, SnapshotFreshness freshness,
                                       Instant observationStartedAt, Instant completedAt,
                                       java.util.List<String> unavailabilityReasons) {
            this(brokerAccountId, providerRegistrationReference, externalAccountId, balances, positions, observedAt,
                    account, orders, deals, positionPnls, positionAvailability, orderAvailability, pnlAvailability,
                    collectionAvailability(deals), pnlComplete, completeness, freshness, observationStartedAt,
                    completedAt, unavailabilityReasons);
        }

        public BrokerAccountSnapshotV2(UUID brokerAccountId, BrokerProviderId provider,
                                       String externalAccountId,
                                       java.util.Map<String, BigDecimal> balances,
                                       java.util.List<PositionSnapshot> positions,
                                       Instant observedAt) {
            this(brokerAccountId,
                    new com.hope.trading.broker_service.connection.domain.BrokerProviderRegistrationCatalog()
                            .referenceFor(provider),
                    externalAccountId, balances, positions, observedAt);
        }
    }
    public record AccountFacts(String valuationAsset, BigDecimal balance, BigDecimal equity,
                                BigDecimal usedMargin, BigDecimal freeMargin,
                                AccountPositionModel positionModel,
                                MarginCalculationModel marginCalculationModel,
                                 Integer monetaryScale,
                                 BigDecimal leverage,
                                 EquityFact equityFact,
                                 DerivedEquityFact derivedEquityFact,
                                 BonusFacts bonusFacts) {
        public AccountFacts {
            valuationAsset = required(valuationAsset, "valuationAsset");
            Objects.requireNonNull(balance);
            positionModel = Objects.requireNonNull(positionModel);
            marginCalculationModel = Objects.requireNonNull(marginCalculationModel);
            if (monetaryScale != null && monetaryScale < 0) {
                throw new IllegalArgumentException("monetaryScale cannot be negative");
            }
            if (leverage != null && leverage.signum() <= 0) {
                throw new IllegalArgumentException("leverage must be positive");
            }
            equityFact = equityFact == null ? EquityFact.unavailable("EQUITY_PROVENANCE_UNAVAILABLE") : equityFact;
            bonusFacts = bonusFacts == null ? BonusFacts.empty() : bonusFacts;
        }

        public AccountFacts(String valuationAsset, BigDecimal balance, BigDecimal equity,
                            BigDecimal usedMargin, BigDecimal freeMargin) {
            this(valuationAsset, balance, equity, usedMargin, freeMargin,
                    AccountPositionModel.UNKNOWN, MarginCalculationModel.UNKNOWN, null, null,
                    EquityFact.unavailable("EQUITY_PROVENANCE_UNAVAILABLE"), null, BonusFacts.empty());
        }

        public AccountFacts(String valuationAsset, BigDecimal balance, BigDecimal equity,
                            BigDecimal usedMargin, BigDecimal freeMargin,
                            AccountPositionModel positionModel,
                            MarginCalculationModel marginCalculationModel,
                            Integer monetaryScale, BigDecimal leverage) {
            this(valuationAsset, balance, equity, usedMargin, freeMargin, positionModel,
                    marginCalculationModel, monetaryScale, leverage,
                    EquityFact.unavailable("EQUITY_PROVENANCE_UNAVAILABLE"), null, BonusFacts.empty());
        }

        public AccountFacts(String valuationAsset, BigDecimal balance, BigDecimal equity,
                            BigDecimal usedMargin, BigDecimal freeMargin,
                            AccountPositionModel positionModel,
                            MarginCalculationModel marginCalculationModel,
                            Integer monetaryScale, BigDecimal leverage,
                            EquityFact equityFact, DerivedEquityFact derivedEquityFact) {
            this(valuationAsset, balance, equity, usedMargin, freeMargin, positionModel,
                    marginCalculationModel, monetaryScale, leverage, equityFact, derivedEquityFact,
                    BonusFacts.empty());
        }
    }
    public record BonusFacts(BigDecimal managerBonus, BigDecimal ibBonus, BigDecimal nonWithdrawableBonus) {
        public static BonusFacts empty() {
            return new BonusFacts(null, null, null);
        }
    }
    public record DerivedEquityFact(BigDecimal value, String currency, String provenance,
                                    String calculationVersion, String hypothesis,
                                    String consistencyStatus, String validationStatus,
                                    Instant observedAt, Instant capturedAt, List<String> reasons) {
        public DerivedEquityFact {
            if (value == null || value.signum() < 0 || currency == null || currency.isBlank()
                    || provenance == null || provenance.isBlank()
                    || calculationVersion == null || calculationVersion.isBlank()
                    || hypothesis == null || hypothesis.isBlank()
                    || consistencyStatus == null || consistencyStatus.isBlank()
                    || validationStatus == null || validationStatus.isBlank()
                    || observedAt == null || capturedAt == null) {
                throw new IllegalArgumentException("derived equity diagnostic is incomplete");
            }
            reasons = List.copyOf(reasons == null ? List.of() : reasons);
        }
    }
    public enum AccountPositionModel { HEDGED, NETTED, SPREAD_BETTING, UNKNOWN }
    public enum MarginCalculationModel { MAX, SUM, NET, UNKNOWN }
    public enum SnapshotCollectionAvailability { UNAVAILABLE_OR_ABSENT, AVAILABLE_EMPTY, AVAILABLE_NON_EMPTY, TRUNCATED }
    public record PositionPnlSnapshot(String brokerPositionReference, BigDecimal grossUnrealizedPnl,
                                      BigDecimal netUnrealizedPnl, Integer monetaryScale) {
        public PositionPnlSnapshot {
            brokerPositionReference = required(brokerPositionReference, "brokerPositionReference");
            if (monetaryScale != null && monetaryScale < 0) {
                throw new IllegalArgumentException("monetaryScale cannot be negative");
            }
        }
    }
    public record PositionSnapshot(String instrument, BigDecimal signedQuantity, BigDecimal entryPrice,
                                   Instant observedAt, String brokerPositionReference,
                                   BigDecimal margin, BigDecimal stopLoss,
                                   /* Absent when the provider or an older snapshot does not give them. */
                                   BigDecimal takeProfit, Instant openedAt) {
        public PositionSnapshot(String instrument, BigDecimal signedQuantity, BigDecimal entryPrice,
                                Instant observedAt, String brokerPositionReference) {
            this(instrument, signedQuantity, entryPrice, observedAt, brokerPositionReference, null, null, null, null);
        }
    }

    public record ResolveTargetRequest(UUID brokerAccountId, String brokerPositionReference) {
        public ResolveTargetRequest {
            Objects.requireNonNull(brokerAccountId);
            brokerPositionReference = required(brokerPositionReference, "brokerPositionReference");
        }
    }
    public record ResolvedPositionCloseTarget(UUID brokerAccountId, String resolvedMutationScope) {
        public ResolvedPositionCloseTarget {
            Objects.requireNonNull(brokerAccountId);
            resolvedMutationScope = required(resolvedMutationScope, "resolvedMutationScope");
        }
    }
    public record ExecuteCloseRequest(UUID brokerAccountId, String resolvedMutationScope,
                                      BigDecimal closeQuantity, String idempotencyKey) {
        public ExecuteCloseRequest(UUID brokerAccountId, String resolvedMutationScope, String idempotencyKey) {
            this(brokerAccountId, resolvedMutationScope, null, idempotencyKey);
        }
        public ExecuteCloseRequest {
            Objects.requireNonNull(brokerAccountId);
            resolvedMutationScope = required(resolvedMutationScope, "resolvedMutationScope");
            if (closeQuantity != null && closeQuantity.signum() <= 0) {
                throw new IllegalArgumentException("closeQuantity must be positive");
            }
            idempotencyKey = required(idempotencyKey, "idempotencyKey");
        }
    }
    public sealed interface CloseResult permits CloseAcknowledged, CloseRejected, CloseUnknown {}
    public record CloseAcknowledged(String externalOrderId, String correlationId) implements CloseResult {
        public CloseAcknowledged { externalOrderId = required(externalOrderId, "externalOrderId"); correlationId = required(correlationId, "correlationId"); }
    }
    public record CloseRejected(String externalOrderId, String reasonCode) implements CloseResult {
        public CloseRejected { reasonCode = required(reasonCode, "reasonCode"); }
    }
    public record CloseUnknown(String reasonCode) implements CloseResult {
        public CloseUnknown { reasonCode = required(reasonCode, "reasonCode"); }
    }
    /**
     * {@code attemptedAt} is when the caller last knew the close was being sent, or null when it does not know.
     * A provider that lists its orders late needs it before it can say that a close was not executed.
     */
    public record ReconcileCloseRequest(UUID brokerAccountId, String resolvedMutationScope, String idempotencyKey,
                                        Instant attemptedAt) {
        public ReconcileCloseRequest(UUID brokerAccountId, String resolvedMutationScope, String idempotencyKey) {
            this(brokerAccountId, resolvedMutationScope, idempotencyKey, null);
        }
        public ReconcileCloseRequest {
            Objects.requireNonNull(brokerAccountId);
            resolvedMutationScope = required(resolvedMutationScope, "resolvedMutationScope");
            idempotencyKey = required(idempotencyKey, "idempotencyKey");
        }
    }
    public sealed interface ReconciliationCloseResult permits ExposureConfirmedAbsent,
            ExposureConfirmedPartial, CommandConfirmedNotExecuted, Inconclusive {}
    public record ExposureConfirmedAbsent() implements ReconciliationCloseResult {}
    public record ExposureConfirmedPartial(BigDecimal remainingQuantity) implements ReconciliationCloseResult {
        public ExposureConfirmedPartial {
            if (remainingQuantity == null || remainingQuantity.signum() <= 0) {
                throw new IllegalArgumentException("remainingQuantity must be positive");
            }
        }
    }
    /** {@code settled} is true when the provider proves that the close can no longer be executed. */
    public record CommandConfirmedNotExecuted(boolean settled) implements ReconciliationCloseResult {
        public CommandConfirmedNotExecuted() { this(false); }
    }
    public record Inconclusive(String reasonCode) implements ReconciliationCloseResult { public Inconclusive { reasonCode = required(reasonCode, "reasonCode"); } }

    public record FillSnapshot(String fillId, BigDecimal quantity, BigDecimal price, BigDecimal fee, Instant executedAt) {}
    public record OrderSnapshot(String externalOrderId, String clientOrderId, OrderStatus status,
            BigDecimal quantity, BigDecimal filledQuantity, List<FillSnapshot> fills, Instant observedAt) {
        public OrderSnapshot { fills=List.copyOf(fills); }
    }
    public record RiskSnapshot(UUID brokerAccountId, long snapshotVersion, Instant observedAt,
            SnapshotCompleteness completeness, List<String> unavailabilityReasons,
            Map<String, BigDecimal> assetBalances, AccountRiskFacts account,
            List<RiskPosition> positions, List<ClosedTrade> closedTrades,
            List<LedgerEntry> ledgerEntries) {
        public RiskSnapshot {
            Objects.requireNonNull(brokerAccountId); Objects.requireNonNull(observedAt);
            Objects.requireNonNull(completeness); unavailabilityReasons=List.copyOf(new java.util.LinkedHashSet<>(unavailabilityReasons));
            assetBalances=Map.copyOf(assetBalances); positions=List.copyOf(positions);
            closedTrades=List.copyOf(closedTrades); ledgerEntries=List.copyOf(ledgerEntries);
        }
    }
    public record AccountRiskFacts(String valuationAsset, BigDecimal balance, BigDecimal equity,
            BigDecimal margin, BigDecimal startingBalance, EquityFact equityFact) {
        public AccountRiskFacts(String valuationAsset, BigDecimal balance, BigDecimal equity,
                                BigDecimal margin, BigDecimal startingBalance) {
            this(valuationAsset, balance, equity, margin, startingBalance,
                    EquityFact.unavailable("EQUITY_PROVENANCE_UNAVAILABLE"));
        }
    }
    public record RiskPosition(UUID positionId, String providerPositionReference,
            String providerReferenceProvenance, String instrument, BigDecimal signedQuantity,
            BigDecimal entryPrice, BigDecimal cost, BigDecimal marketValue,
            BigDecimal unrealizedPnl, BigDecimal margin, BigDecimal protectedQuantity,
            List<ProtectiveStop> protectiveStops) {
        public RiskPosition { protectiveStops=List.copyOf(protectiveStops); }
    }
    public record ProtectiveStop(String providerOrderReference,
            String providerReferenceProvenance, BigDecimal quantity, BigDecimal stopPrice) {}
    public record ClosedTrade(String providerTradeReference, String providerPositionReference,
            String instrument, String settlementAsset, Side side, BigDecimal quantity,
            BigDecimal price, BigDecimal fee, BigDecimal realizedPnl,
            Instant closedAt, BigDecimal swap, boolean closingPosition,
            /* Order this trade filled, or null when the provider does not prove a fill. */
            String filledOrderReference,
            /* Account balance just after this trade closed a position, or null when the provider does not give it. */
            BigDecimal balanceAfter) {
        public ClosedTrade(String providerTradeReference, String providerPositionReference,
                           String instrument, String settlementAsset, Side side, BigDecimal quantity,
                           BigDecimal price, BigDecimal fee, BigDecimal realizedPnl,
                           Instant closedAt, BigDecimal swap, boolean closingPosition) {
            this(providerTradeReference, providerPositionReference, instrument, settlementAsset, side, quantity,
                    price, fee, realizedPnl, closedAt, swap, closingPosition, null, null);
        }

        public ClosedTrade(String providerTradeReference, String instrument, String settlementAsset, Side side,
                           BigDecimal quantity, BigDecimal price, BigDecimal fee, BigDecimal realizedPnl,
                           Instant closedAt) {
            this(providerTradeReference, null, instrument, settlementAsset, side, quantity, price, fee,
                    realizedPnl, closedAt, null, realizedPnl != null);
        }

        public ClosedTrade(String providerTradeReference, String instrument, String settlementAsset, Side side,
                           BigDecimal quantity, BigDecimal price, BigDecimal fee, BigDecimal realizedPnl,
                           Instant closedAt, BigDecimal swap) {
            this(providerTradeReference, null, instrument, settlementAsset, side, quantity, price, fee,
                    realizedPnl, closedAt, swap, realizedPnl != null || swap != null);
        }
    }
    private static SnapshotCollectionAvailability collectionAvailability(List<?> values) {
        return values.isEmpty() ? SnapshotCollectionAvailability.AVAILABLE_EMPTY
                : SnapshotCollectionAvailability.AVAILABLE_NON_EMPTY;
    }
    private static void validateCollection(SnapshotCollectionAvailability availability,
                                           List<?> values, String name) {
        if (availability == SnapshotCollectionAvailability.UNAVAILABLE_OR_ABSENT && !values.isEmpty()) {
            throw new IllegalArgumentException(name + " cannot contain values when unavailable");
        }
        if (availability == SnapshotCollectionAvailability.AVAILABLE_EMPTY && !values.isEmpty()) {
            throw new IllegalArgumentException(name + " cannot contain values when empty");
        }
        if (availability == SnapshotCollectionAvailability.AVAILABLE_NON_EMPTY && values.isEmpty()) {
            throw new IllegalArgumentException(name + " must contain values when non-empty");
        }
    }
    public record LedgerEntry(String providerLedgerReference, String asset, String type,
            BigDecimal amount, BigDecimal fee, BigDecimal balance, Instant occurredAt) {}
    private static String required(String value,String name){String v=Objects.requireNonNull(value,name).trim();if(v.isEmpty())throw new IllegalArgumentException(name+" is required");return v;}
}
