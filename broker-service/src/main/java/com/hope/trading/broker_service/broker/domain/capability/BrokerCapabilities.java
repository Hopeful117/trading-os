package com.hope.trading.broker_service.broker.domain.capability;

import com.hope.trading.broker_service.broker.domain.model.BrokerModels.*;
import java.util.List;
import java.util.UUID;
import java.time.Instant;

public final class BrokerCapabilities {
    private BrokerCapabilities() {}
    public interface AuthenticationCapability { void verify(UUID brokerAccountId); }
    public interface AccountCapability { AccountSnapshot account(UUID brokerAccountId); }
    public interface PositionCapability { List<PositionSnapshot> positions(UUID brokerAccountId); }
    public interface OrderCapability { List<OrderSnapshot> orders(UUID brokerAccountId); void cancel(UUID brokerAccountId,String externalOrderId); }
    public interface ExecutionCapability { ExecutionResult execute(ExecutionRequest request); }
    public interface ReconciliationCapability { ReconciliationResult reconcile(ReconciliationRequest request); }
    public interface RiskSnapshotCapability {
        RiskSnapshot snapshot(UUID brokerAccountId, Instant closedFrom, Instant closedTo);
    }
    public interface AuthoritativeSnapshotCapability {
        BrokerAccountSnapshotV2 snapshot(UUID brokerAccountId);

        default BrokerAccountSnapshotV2 snapshot(UUID brokerAccountId, SnapshotTrigger trigger) {
            return snapshot(brokerAccountId);
        }
    }
    public interface TechnicalCapability {
        TechnicalCapabilities capabilities(UUID brokerAccountId, String instrument);

        default List<TechnicalCapabilities> capabilities(UUID brokerAccountId, List<String> instruments) {
            return instruments.stream()
                    .map(instrument -> capabilities(brokerAccountId, instrument))
                    .toList();
        }
    }
    public interface MarginCapability {
        MarginPreview preview(MarginPreviewRequest request);
    }
    public interface PositionManagementCapability {
        ResolvedPositionCloseTarget resolveTarget(ResolveTargetRequest request);
        CloseResult executeClose(ExecuteCloseRequest request);
        ReconciliationCloseResult reconcile(ReconcileCloseRequest request);
    }
}
