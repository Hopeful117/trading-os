package com.hope.trading.broker_service.ctrader.authentication;

import java.util.List;
import java.time.Instant;
import java.math.BigDecimal;
import com.hope.trading.broker_service.ctrader.synchronization.CTraderReadOnlyObservation;
import com.hope.trading.broker_service.ctrader.execution.CTraderExecutionInstrumentContract;
import com.hope.trading.broker_service.ctrader.metadata.CTraderInstrumentMetadata;

public interface CTraderOpenApiClient {
    List<String> discoverAuthorizedAccountIds(CTraderToken token);

    void authorizeAccount(CTraderToken token, String externalAccountId);

    default boolean isDemoAccount(CTraderToken token, String externalAccountId) {
        throw new CTraderAuthenticationException("cTrader account environment is unavailable");
    }

    default CTraderOrderResponse submitOrder(CTraderToken token, CTraderOrderRequest request) {
        throw new CTraderAuthenticationException("cTrader order execution is unavailable");
    }

    default CTraderClosePositionResponse closePosition(CTraderToken token, CTraderClosePositionRequest request) {
        throw new CTraderAuthenticationException("cTrader position management is unavailable");
    }

    /**
     * Looks up entry orders by client order id among pending orders and order history.
     * The history is complete only when cTrader returned every order of the window.
     */
    default CTraderOrderLookup findOrders(CTraderToken token, String externalAccountId, String clientOrderId,
                                          Instant from, Instant to) {
        throw new CTraderAuthenticationException("cTrader order lookup is unavailable");
    }

    record CTraderOrderLookup(List<CTraderFoundOrder> matches, boolean historyComplete) {
        public CTraderOrderLookup {
            matches = List.copyOf(matches);
        }
    }

    record CTraderFoundOrder(String externalOrderId, String status) {
    }

    record CTraderOrderRequest(String externalAccountId, String instrument, String side,
                                String orderType, BigDecimal quantity, BigDecimal limitPrice,
                                BigDecimal stopLossPrice, List<BigDecimal> takeProfitPrices,
                                BigDecimal referencePrice, String clientOrderId) {
        public CTraderOrderRequest(String externalAccountId, String instrument, String side,
                                   String orderType, BigDecimal quantity, BigDecimal limitPrice,
                                   BigDecimal stopLossPrice, String clientOrderId) {
            this(externalAccountId, instrument, side, orderType, quantity, limitPrice,
                    stopLossPrice, List.of(), null, clientOrderId);
        }

        public CTraderOrderRequest(String externalAccountId, String instrument, String side,
                                   String orderType, BigDecimal quantity, BigDecimal limitPrice,
                                   BigDecimal stopLossPrice, List<BigDecimal> takeProfitPrices,
                                   String clientOrderId) {
            this(externalAccountId, instrument, side, orderType, quantity, limitPrice,
                    stopLossPrice, takeProfitPrices, null, clientOrderId);
        }
    }

    record CTraderOrderResponse(String externalOrderId) {
    }

    record CTraderClosePositionRequest(String externalAccountId, long positionId, String instrument,
                                       BigDecimal quantity, String clientRequestId) {
    }

    record CTraderClosePositionResponse(String externalOrderId, String correlationId) {
    }

    /** Same observation, recorded against the allowance of automatic synchronization. */
    default CTraderReadOnlyObservation automaticReadOnlyObservation(CTraderToken token, String externalAccountId,
                                                                    Instant from, Instant to) {
        return readOnlyObservation(token, externalAccountId, from, to);
    }

    default CTraderReadOnlyObservation readOnlyObservation(CTraderToken token,
                                                            String externalAccountId,
                                                            Instant from,
                                                            Instant to) {
        throw new CTraderAuthenticationException("cTrader read-only synchronization is unavailable");
    }

    default CTraderExecutionInstrumentContract readExecutionInstrumentContract(CTraderToken token,
                                                                                 String externalAccountId,
                                                                                 String instrument) {
        throw new CTraderAuthenticationException("cTrader instrument metadata is unavailable");
    }

    default CTraderInstrumentMetadata readInstrumentMetadata(CTraderToken token,
                                                              String externalAccountId,
                                                              String instrument) {
        throw new CTraderAuthenticationException("cTrader economic metadata is unavailable");
    }

    default CTraderQuote readCurrentQuote(CTraderToken token, String externalAccountId, String instrument) {
        throw new CTraderAuthenticationException("cTrader quote is unavailable");
    }

    default CTraderExpectedMargin expectedMargin(CTraderToken token, String externalAccountId,
                                                  String instrument, String side, BigDecimal quantity) {
        throw new CTraderAuthenticationException("cTrader expected margin is unavailable");
    }

    record CTraderExpectedMargin(String instrument, String side, BigDecimal amount,
                                 String currency, long sourceVersion, Instant observedAt) {
        public CTraderExpectedMargin {
            if (instrument == null || instrument.isBlank()) throw new IllegalArgumentException("margin instrument is required");
            if (side == null || side.isBlank()) throw new IllegalArgumentException("margin side is required");
            if (amount == null || amount.signum() <= 0) throw new IllegalArgumentException("margin amount must be positive");
            if (currency == null || currency.isBlank()) throw new IllegalArgumentException("margin currency is required");
            if (sourceVersion < 1 || observedAt == null) throw new IllegalArgumentException("margin provenance is required");
        }
    }

    record CTraderQuote(String instrument, BigDecimal bid, BigDecimal ask, Instant observedAt) {
        public CTraderQuote {
            if (instrument == null || instrument.isBlank()) throw new IllegalArgumentException("quote instrument is required");
            if (bid == null || bid.signum() <= 0) throw new IllegalArgumentException("quote bid must be positive");
            if (ask == null || ask.signum() <= 0) throw new IllegalArgumentException("quote ask must be positive");
            if (ask.compareTo(bid) < 0) throw new IllegalArgumentException("quote ask must not be below bid");
            if (observedAt == null) throw new IllegalArgumentException("quote timestamp is required");
        }
    }
}
