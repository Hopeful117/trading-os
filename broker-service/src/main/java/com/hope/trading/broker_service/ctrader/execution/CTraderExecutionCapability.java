package com.hope.trading.broker_service.ctrader.execution;

import com.hope.trading.broker_service.broker.domain.capability.BrokerCapabilities.ExecutionCapability;
import com.hope.trading.broker_service.broker.domain.capability.BrokerCapabilities.ReconciliationCapability;
import com.hope.trading.broker_service.broker.domain.model.BrokerModels.*;
import com.hope.trading.broker_service.connection.application.BrokerConnectionRepository;
import com.hope.trading.broker_service.connection.domain.BrokerConnection;
import com.hope.trading.broker_service.connection.domain.BrokerConnectionStatus;
import com.hope.trading.broker_service.connection.domain.BrokerPermission;
import com.hope.trading.broker_service.connection.domain.BrokerProviderId;
import com.hope.trading.broker_service.ctrader.authentication.CTraderAuthenticationException;
import com.hope.trading.broker_service.ctrader.authentication.CTraderOpenApiClient;
import com.hope.trading.broker_service.ctrader.authentication.CTraderOutcomeUnknownException;
import com.hope.trading.broker_service.ctrader.authentication.CTraderToken;
import com.hope.trading.broker_service.ctrader.authentication.CTraderTokenCodec;
import com.hope.trading.broker_service.ctrader.authentication.CTraderSafetyException;
import com.hope.trading.broker_service.ctrader.config.CTraderProperties;
import com.hope.trading.broker_service.ctrader.config.CTraderSafetyProperties;
import com.hope.trading.broker_service.secret.application.SecretReader;
import com.hope.trading.broker_service.secret.domain.CredentialReference;
import com.hope.trading.broker_service.secret.domain.PlainSecret;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public final class CTraderExecutionCapability implements ExecutionCapability, ReconciliationCapability {
    private static final Duration ORDER_HISTORY_WINDOW = Duration.ofDays(7);
    /** cTrader does not document how fast a new order reaches the order list. */
    private static final Duration ABSENCE_SETTLING_DELAY = Duration.ofSeconds(60);

    private final BrokerConnectionRepository connections;
    private final SecretReader secrets;
    private final CTraderOpenApiClient client;
    private final CTraderProperties properties;
    private final CTraderSafetyProperties safety;
    private final Clock clock;
    private final SubmissionAttempts attempts = new SubmissionAttempts();

    public CTraderExecutionCapability(BrokerConnectionRepository connections, SecretReader secrets,
                                      CTraderOpenApiClient client, CTraderProperties properties, Clock clock) {
        this(connections, secrets, client, properties, clock,
                new CTraderSafetyProperties(false, false, 1000, 700, 800,
                        Duration.ofMinutes(20), Duration.ofMinutes(30)));
    }

    @Autowired
    public CTraderExecutionCapability(BrokerConnectionRepository connections, SecretReader secrets,
                                      CTraderOpenApiClient client, CTraderProperties properties, Clock clock,
                                      CTraderSafetyProperties safety) {
        this.connections = connections;
        this.secrets = secrets;
        this.client = client;
        this.properties = properties;
        this.clock = clock;
        this.safety = safety;
    }

    public boolean enabled() {
        return safety.executionEnabled();
    }

    @Override
    public ExecutionResult execute(ExecutionRequest request) {
        try {
            if (!enabled()) throw new CTraderSafetyException("cTrader execution is disabled by safety policy");
            requireSupportedProtectionConfiguration(request);
            if (!freshTradabilityEvidence(request)) {
                throw new CTraderAuthenticationException("CTRADER_MARKET_TRADABILITY_UNKNOWN");
            }
            BrokerConnection connection = requireExecutionConnection(request.brokerAccountId());
            try (PlainSecret secret = secrets.read(new CredentialReference(connection.activeCredentialReference()))) {
                CTraderToken token = CTraderTokenCodec.decode(secret.copyValue());
                requireToken(token);
                requireFreshCompleteObservation(token, connection);
                String clientOrderId = clientOrderId(request.idempotencyKey());
                attempts.started(clientOrderId);
                try {
                    CTraderOpenApiClient.CTraderOrderResponse response = client.submitOrder(token,
                            new CTraderOpenApiClient.CTraderOrderRequest(
                                    connection.externalAccountId(), request.instrument(), request.side().name(),
                                    request.orderType().name(), request.quantity(), request.limitPrice(),
                                    request.stopLossPrice(), request.takeProfitPrices(),
                                    request.referencePrice(), clientOrderId));
                    return new Acknowledged(response.externalOrderId(), request.executionAttemptId().toString());
                } finally {
                    attempts.finished(clientOrderId, clock.instant());
                }
            }
        } catch (CTraderOutcomeUnknownException exception) {
            return new Unknown("CTRADER_OUTCOME_UNKNOWN");
        } catch (CTraderAuthenticationException exception) {
            return new Rejected(null, safeCode(exception));
        } catch (RuntimeException exception) {
            return new Unknown("CTRADER_EXECUTION_UNKNOWN");
        }
    }

    @Override
    public ReconciliationResult reconcile(ReconciliationRequest request) {
        try {
            BrokerConnection connection = requireExecutionConnection(request.brokerAccountId());
            try (PlainSecret secret = secrets.read(new CredentialReference(connection.activeCredentialReference()))) {
                CTraderToken token = CTraderTokenCodec.decode(secret.copyValue());
                requireToken(token);
                Instant now = clock.instant();
                Instant from = now.minus(ORDER_HISTORY_WINDOW);
                String clientOrderId = clientOrderId(request.idempotencyKey());
                var lookup = client.findOrders(token, connection.externalAccountId(), clientOrderId, from, now);
                if (lookup.matches().size() > 1) return new Inconsistent("MULTIPLE_MATCHING_ORDERS");
                if (lookup.matches().size() == 1) {
                    var order = lookup.matches().getFirst();
                    return new ReconciledOrder(order.externalOrderId(), request.executionAttemptId().toString(),
                            orderStatus(order.status()));
                }
                if (!lookup.historyComplete()) return new Inconsistent("CTRADER_ORDER_HISTORY_INCOMPLETE");
                if (!attempts.finishedBetween(clientOrderId, from, now.minus(ABSENCE_SETTLING_DELAY))) {
                    return new Inconsistent("CTRADER_ORDER_ABSENCE_NOT_SETTLED");
                }
                return new ConfirmedAbsent();
            }
        } catch (RuntimeException exception) {
            return new Inconsistent("CTRADER_RECONCILIATION_UNAVAILABLE");
        }
    }

    private BrokerConnection requireExecutionConnection(java.util.UUID brokerAccountId) {
        BrokerConnection connection = connections.findByBrokerAccountId(brokerAccountId)
                .orElseThrow(() -> new CTraderAuthenticationException("cTrader connection is unavailable"));
        if (connection.provider() != BrokerProviderId.CTRADER
                || connection.technicalStatus() != BrokerConnectionStatus.CONNECTED
                || connection.activeCredentialReference() == null
                || connection.externalAccountId() == null
                || !String.valueOf(properties.environment()).equalsIgnoreCase(connection.providerEnvironment())
                || !effectiveDemoEnvironment(connection)
                || !connection.detectedPermissions().contains(BrokerPermission.TRADE)) {
            throw new CTraderAuthenticationException("cTrader demo execution is not admitted");
        }
        return connection;
    }

    private void requireSupportedProtectionConfiguration(ExecutionRequest request) {
        if (request.orderType() == OrderType.MARKET
                && (request.stopLossPrice() != null || !request.takeProfitPrices().isEmpty())) {
            if (request.referencePrice() == null) {
                throw new CTraderAuthenticationException("CTRADER_MARKET_PROTECTION_REFERENCE_REQUIRED");
            }
        }
    }

    private boolean effectiveDemoEnvironment(BrokerConnection connection) {
        if (Boolean.FALSE.equals(connection.providerAccountLive())) return true;
        return Boolean.TRUE.equals(connection.providerAccountLive())
                && "FTMO_FREE".equalsIgnoreCase(properties.accountProgram())
                && properties.environment() != null
                && properties.environment().equalsIgnoreCase(connection.providerEnvironment());
    }

    private boolean freshTradabilityEvidence(ExecutionRequest request) {
        Instant now = clock.instant();
        return "OPEN".equalsIgnoreCase(request.marketTradingStatus())
                && Boolean.TRUE.equals(request.marketTradable())
                && request.marketStateUpdatedAt() != null
                && !request.marketStateUpdatedAt().isAfter(now)
                && !request.marketStateUpdatedAt().isBefore(now.minusSeconds(30));
    }

    private void requireToken(CTraderToken token) {
        if (!token.expiresAt().isAfter(clock.instant())) {
            throw new CTraderAuthenticationException("cTrader authentication has expired");
        }
    }

    private void requireFreshCompleteObservation(CTraderToken token, BrokerConnection connection) {
        Instant now = clock.instant();
        var observation = client.readOnlyObservation(token, connection.externalAccountId(),
                now.minus(Duration.ofDays(7)), now);
        if (!connection.externalAccountId().equals(observation.externalAccountId()) || !observation.complete()
                || observation.completedAt().isBefore(now.minusSeconds(30))) {
            throw new CTraderAuthenticationException("cTrader authoritative snapshot is not fresh and complete");
        }
    }

    private String clientOrderId(String key) {
        return UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private OrderStatus orderStatus(String status) {
        return switch (status == null ? "" : status.toUpperCase(Locale.ROOT)) {
            case "ORDER_STATUS_ACCEPTED", "ACCEPTED", "1" -> OrderStatus.ACKNOWLEDGED;
            case "ORDER_STATUS_FILLED", "FILLED", "2" -> OrderStatus.FILLED;
            case "ORDER_STATUS_REJECTED", "REJECTED", "3" -> OrderStatus.REJECTED;
            case "ORDER_STATUS_CANCELLED", "CANCELLED", "5" -> OrderStatus.CANCELLED;
            default -> OrderStatus.UNKNOWN;
        };
    }

    private String safeCode(CTraderAuthenticationException exception) {
        String message = exception.getMessage() == null ? "CTRADER_AUTHENTICATION_FAILED" : exception.getMessage();
        String normalized = message.replaceAll("[^A-Za-z0-9]+", "_").toUpperCase(Locale.ROOT)
                .replaceAll("_+$", "");
        return normalized.startsWith("CTRADER_")
                ? normalized.substring(0, Math.min(56, normalized.length()))
                : "CTRADER_" + normalized.substring(0, Math.min(48, normalized.length()));
    }

    /** Submission times of this process, used only to decide when an absent order is really absent. */
    private static final class SubmissionAttempts {
        private final Map<String, Instant> finishedAt = new ConcurrentHashMap<>();

        void started(String clientOrderId) {
            finishedAt.put(clientOrderId, Instant.MAX);
        }

        void finished(String clientOrderId, Instant now) {
            finishedAt.put(clientOrderId, now);
            finishedAt.values().removeIf(value -> value.isBefore(now.minus(ORDER_HISTORY_WINDOW)));
        }

        boolean finishedBetween(String clientOrderId, Instant from, Instant to) {
            Instant finished = finishedAt.get(clientOrderId);
            return finished != null && finished.isAfter(from) && !finished.isAfter(to);
        }
    }
}
