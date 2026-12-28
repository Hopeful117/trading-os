package com.hope.trading.broker_service.broker.application.service;

import com.hope.trading.broker_service.broker.domain.capability.BrokerCapabilities.*;
import com.hope.trading.broker_service.broker.domain.capability.SnapshotTrigger;
import com.hope.trading.broker_service.broker.domain.exception.BrokerExceptions.BrokerAuthorizationException;
import com.hope.trading.broker_service.broker.domain.model.BrokerModels.*;
import com.hope.trading.broker_service.broker.infrastructure.monitoring.BrokerOperationsMetrics;
import com.hope.trading.broker_service.broker.application.registry.BrokerProviderRegistry;
import com.hope.trading.broker_service.connection.application.BrokerConnectionRepository;
import com.hope.trading.broker_service.connection.domain.BrokerProviderId;
import com.hope.trading.broker_service.connection.domain.BrokerProviderRegistrationCatalog;
import java.util.*;
import java.time.Clock;
import java.time.Duration;
import org.slf4j.Logger;import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

public final class BrokerOperationServices { private BrokerOperationServices(){}
    private static <T>T require(com.hope.trading.broker_service.broker.domain.provider.BrokerProvider provider,Class<T> type){return provider.capability(type).orElseThrow(()->new com.hope.trading.broker_service.broker.domain.exception.BrokerExceptions.UnsupportedBrokerProviderException("Provider "+provider.id()+" does not support "+type.getSimpleName()));}
    private static void requireOwnership(com.hope.trading.broker_service.connection.application.BrokerConnectionRepository connections,UUID brokerAccountId,UUID ownerId){
        if(connections.findByBrokerAccountIdAndOwnerId(brokerAccountId,ownerId).isEmpty())
            throw new BrokerAuthorizationException("Broker account is not accessible");
    }
     @Service public static final class GetAccountService {private final BrokerProviderResolver providers;private final BrokerOperationsMetrics metrics;public GetAccountService(BrokerProviderResolver p,BrokerOperationsMetrics m){providers=p;metrics=m;}public AccountSnapshot get(UUID id){return metrics.record("account",()->require(providers.resolve(id),AccountCapability.class).account(id));}}
       @Service public static class GetAccountSnapshotV2Service {
          private static final Duration FRESH_SNAPSHOT_MAX_AGE = Duration.ofSeconds(30);
         private final BrokerProviderResolver providers;
         private final BrokerOperationsMetrics metrics;
          private final BrokerConnectionRepository connections;
          private final BrokerProviderRegistrationCatalog providerRegistrations;
           private final com.hope.trading.broker_service.broker.infrastructure.persistence.RiskSnapshotPersistence snapshots;
           private final Clock clock;

          public GetAccountSnapshotV2Service(BrokerProviderResolver providers, BrokerOperationsMetrics metrics,
                                               BrokerConnectionRepository connections,
                                               BrokerProviderRegistrationCatalog providerRegistrations,
                                               com.hope.trading.broker_service.broker.infrastructure.persistence.RiskSnapshotPersistence snapshots,
                                               Clock clock) {
             this.providers = providers;
             this.metrics = metrics;
              this.connections = connections;
               this.providerRegistrations = providerRegistrations;
               this.snapshots = snapshots;
               this.clock = clock;
         }

         public BrokerAccountSnapshotV2 get(UUID ownerId, UUID brokerAccountId) {
               return get(ownerId, brokerAccountId, SnapshotTrigger.USER_REQUEST);
         }

         public BrokerAccountSnapshotV2 get(UUID ownerId, UUID brokerAccountId, SnapshotTrigger trigger) {
               var connection = connections.findByBrokerAccountIdAndOwnerId(brokerAccountId, ownerId)
                       .orElseThrow(() -> new BrokerAuthorizationException("Broker account is not accessible"));
               var now = clock.instant();
                var reusable = snapshots.latestFresh(brokerAccountId,
                        providerRegistrations.referenceFor(connection.provider()), connection.externalAccountId(),
                        now, FRESH_SNAPSHOT_MAX_AGE);
               if (reusable.isPresent()) {
                    return reusable.get();
               }
               var provider = providers.resolve(brokerAccountId);
              var authoritative = provider.capability(AuthoritativeSnapshotCapability.class);
              if (authoritative.isPresent()) {
                   return metrics.record("account_snapshot_v2", () -> persist(authoritative.get().snapshot(brokerAccountId, trigger)));
              }
              var account = require(provider, AccountCapability.class).account(brokerAccountId);
             var positions = require(provider, PositionCapability.class).positions(brokerAccountId);
              return metrics.record("account_snapshot_v2", () -> persist(new BrokerAccountSnapshotV2(
                       brokerAccountId, providerRegistrations.referenceFor(connection.provider()), connection.externalAccountId(),
                      account.balances(), positions, account.observedAt())));
          }
          private BrokerAccountSnapshotV2 persist(BrokerAccountSnapshotV2 snapshot) {
              snapshots.persist(snapshot);
              return snapshot;
          }
      }
      @Service public static final class GetLatestAccountSnapshotV2Service {
          private final BrokerConnectionRepository connections;
          private final com.hope.trading.broker_service.broker.infrastructure.persistence.RiskSnapshotPersistence snapshots;

          public GetLatestAccountSnapshotV2Service(BrokerConnectionRepository connections,
                  com.hope.trading.broker_service.broker.infrastructure.persistence.RiskSnapshotPersistence snapshots) {
              this.connections = connections;
              this.snapshots = snapshots;
          }

          public Optional<BrokerAccountSnapshotV2> get(UUID ownerId, UUID brokerAccountId) {
              requireOwnership(connections, brokerAccountId, ownerId);
              return snapshots.latest(brokerAccountId);
          }
      }
    @Service public static final class GetPositionsService {private final BrokerProviderResolver providers;private final BrokerOperationsMetrics metrics;public GetPositionsService(BrokerProviderResolver p,BrokerOperationsMetrics m){providers=p;metrics=m;}public List<PositionSnapshot> get(UUID id){return metrics.record("positions",()->require(providers.resolve(id),PositionCapability.class).positions(id));}}
    @Service public static final class GetOrdersService {private final BrokerProviderResolver providers;private final BrokerOperationsMetrics metrics;public GetOrdersService(BrokerProviderResolver p,BrokerOperationsMetrics m){providers=p;metrics=m;}public List<OrderSnapshot> get(UUID id){return metrics.record("orders",()->require(providers.resolve(id),OrderCapability.class).orders(id));}}
    @Service public static final class ExecuteOrderService {private static final Logger log=LoggerFactory.getLogger(ExecuteOrderService.class);private final BrokerProviderResolver providers;private final BrokerOperationsMetrics metrics;private final com.hope.trading.broker_service.connection.application.BrokerConnectionRepository connections;public ExecuteOrderService(BrokerProviderResolver p,BrokerOperationsMetrics m,com.hope.trading.broker_service.connection.application.BrokerConnectionRepository c){providers=p;metrics=m;connections=c;}public ExecutionResult execute(ExecutionRequest r,UUID ownerId){log.info("broker_execution providerAccount={} attempt={}",r.brokerAccountId(),r.executionAttemptId());requireOwnership(connections,r.brokerAccountId(),ownerId);return metrics.record("execution",()->require(providers.resolve(r.brokerAccountId()),ExecutionCapability.class).execute(r));}}
    @Service public static final class CancelOrderService {private final BrokerProviderResolver providers;private final BrokerOperationsMetrics metrics;private final com.hope.trading.broker_service.connection.application.BrokerConnectionRepository connections;public CancelOrderService(BrokerProviderResolver p,BrokerOperationsMetrics m,com.hope.trading.broker_service.connection.application.BrokerConnectionRepository c){providers=p;metrics=m;connections=c;}public void cancel(UUID id,String order,UUID ownerId){requireOwnership(connections,id,ownerId);metrics.record("cancel",()->require(providers.resolve(id),OrderCapability.class).cancel(id,order));}}
    @Service public static final class ReconcileExecutionService {private static final Logger log=LoggerFactory.getLogger(ReconcileExecutionService.class);private final BrokerProviderResolver providers;private final BrokerOperationsMetrics metrics;private final com.hope.trading.broker_service.connection.application.BrokerConnectionRepository connections;public ReconcileExecutionService(BrokerProviderResolver p,BrokerOperationsMetrics m,com.hope.trading.broker_service.connection.application.BrokerConnectionRepository c){providers=p;metrics=m;connections=c;}public ReconciliationResult reconcile(ReconciliationRequest r,UUID ownerId){log.info("broker_reconciliation providerAccount={} attempt={}",r.brokerAccountId(),r.executionAttemptId());requireOwnership(connections,r.brokerAccountId(),ownerId);return metrics.record("reconciliation",()->require(providers.resolve(r.brokerAccountId()),ReconciliationCapability.class).reconcile(r));}}
    @Service public static class GetRiskSnapshotService {private final BrokerProviderResolver providers;private final BrokerOperationsMetrics metrics;private final BrokerConnectionRepository connections;public GetRiskSnapshotService(BrokerProviderResolver p,BrokerOperationsMetrics m,BrokerConnectionRepository c){providers=p;metrics=m;connections=c;}public RiskSnapshot get(UUID ownerId,UUID id,java.time.Instant from,java.time.Instant to){Objects.requireNonNull(ownerId,"ownerId");Objects.requireNonNull(from,"from");Objects.requireNonNull(to,"to");if(!from.isBefore(to))throw new IllegalArgumentException("from must be before to");if(connections.findByBrokerAccountIdAndOwnerId(id,ownerId).isEmpty())throw new BrokerAuthorizationException("Broker account is not accessible");return metrics.record("risk_snapshot",()->require(providers.resolve(id),RiskSnapshotCapability.class).snapshot(id,from,to));}}
      @Service public static class GetTechnicalCapabilitiesService {
        private final BrokerProviderResolver providers;
        private final BrokerOperationsMetrics metrics;
        private final BrokerConnectionRepository connections;
        public GetTechnicalCapabilitiesService(BrokerProviderResolver p,BrokerOperationsMetrics m,BrokerConnectionRepository c){providers=p;metrics=m;connections=c;}
          public TechnicalCapabilities get(UUID ownerId,UUID id,String instrument){
              requireOwnership(connections,id,ownerId);
              return metrics.record("capabilities",()->require(providers.resolve(id),TechnicalCapability.class).capabilities(id,instrument));
          }
          public List<TechnicalCapabilities> get(UUID ownerId,UUID id,List<String> instruments){
              requireOwnership(connections,id,ownerId);
              return metrics.record("capabilities_batch",()->require(providers.resolve(id),TechnicalCapability.class).capabilities(id,instruments));
          }
      }
     @Service public static class GetProviderTechnicalCapabilitiesService {
         private final BrokerProviderRegistry providers;
         private final BrokerOperationsMetrics metrics;
         public GetProviderTechnicalCapabilitiesService(BrokerProviderRegistry p,BrokerOperationsMetrics m){providers=p;metrics=m;}
          public TechnicalCapabilities get(BrokerProviderId provider, UUID accountId, String instrument){
              return metrics.record("provider_capabilities",()->require(providers.resolve(provider),TechnicalCapability.class)
                      .capabilities(accountId,instrument));
          }
          public List<TechnicalCapabilities> get(BrokerProviderId provider, UUID accountId, List<String> instruments){
              return metrics.record("provider_capabilities_batch",()->require(providers.resolve(provider),TechnicalCapability.class)
                      .capabilities(accountId,instruments));
          }
      }
     @Service public static class PreviewMarginService {
        private final BrokerProviderResolver providers;
        private final BrokerOperationsMetrics metrics;
        private final BrokerConnectionRepository connections;
        public PreviewMarginService(BrokerProviderResolver p,BrokerOperationsMetrics m,BrokerConnectionRepository c){providers=p;metrics=m;connections=c;}
         public MarginPreview preview(MarginPreviewRequest request,UUID ownerId){
             requireOwnership(connections,request.brokerAccountId(),ownerId);
             return metrics.record("margin_preview",()->require(providers.resolve(request.brokerAccountId()),MarginCapability.class).preview(request));
         }
     }
     @Service public static class PreviewProviderMarginService {
         private final BrokerProviderRegistry providers;
         private final BrokerOperationsMetrics metrics;
         public PreviewProviderMarginService(BrokerProviderRegistry p,BrokerOperationsMetrics m){providers=p;metrics=m;}
         public MarginPreview preview(BrokerProviderId provider, MarginPreviewRequest request){
             return metrics.record("provider_margin_preview",()->require(providers.resolve(provider),MarginCapability.class)
                     .preview(request));
         }
     }

    @Service public static final class ResolveTargetService {
        private static final Logger log = LoggerFactory.getLogger(ResolveTargetService.class);
        private final BrokerProviderResolver providers;
        private final BrokerOperationsMetrics metrics;
        private final BrokerConnectionRepository connections;
        public ResolveTargetService(BrokerProviderResolver p, BrokerOperationsMetrics m, BrokerConnectionRepository c) { providers = p; metrics = m; connections = c; }
        public ResolvedPositionCloseTarget resolve(ResolveTargetRequest request, UUID ownerId) {
            log.info("broker_resolve_target providerAccount={} reference={}", request.brokerAccountId(), request.brokerPositionReference());
            requireOwnership(connections, request.brokerAccountId(), ownerId);
            return metrics.record("resolve_target", () -> require(providers.resolve(request.brokerAccountId()), PositionManagementCapability.class).resolveTarget(request));
        }
    }
    @Service public static final class ExecuteCloseService {
        private static final Logger log = LoggerFactory.getLogger(ExecuteCloseService.class);
        private final BrokerProviderResolver providers;
        private final BrokerOperationsMetrics metrics;
        private final BrokerConnectionRepository connections;
        public ExecuteCloseService(BrokerProviderResolver p, BrokerOperationsMetrics m, BrokerConnectionRepository c) { providers = p; metrics = m; connections = c; }
        public CloseResult execute(ExecuteCloseRequest request, UUID ownerId) {
            log.info("broker_execute_close providerAccount={} scope={}", request.brokerAccountId(), request.resolvedMutationScope());
            requireOwnership(connections, request.brokerAccountId(), ownerId);
            return metrics.record("execute_close", () -> require(providers.resolve(request.brokerAccountId()), PositionManagementCapability.class).executeClose(request));
        }
    }
    @Service public static final class ReconcileCloseService {
        private static final Logger log = LoggerFactory.getLogger(ReconcileCloseService.class);
        private final BrokerProviderResolver providers;
        private final BrokerOperationsMetrics metrics;
        private final BrokerConnectionRepository connections;
        public ReconcileCloseService(BrokerProviderResolver p, BrokerOperationsMetrics m, BrokerConnectionRepository c) { providers = p; metrics = m; connections = c; }
        public ReconciliationCloseResult reconcile(ReconcileCloseRequest request, UUID ownerId) {
            log.info("broker_reconcile_close providerAccount={} scope={}", request.brokerAccountId(), request.resolvedMutationScope());
            requireOwnership(connections, request.brokerAccountId(), ownerId);
            return metrics.record("reconcile_close", () -> require(providers.resolve(request.brokerAccountId()), PositionManagementCapability.class).reconcile(request));
        }
    }
}
