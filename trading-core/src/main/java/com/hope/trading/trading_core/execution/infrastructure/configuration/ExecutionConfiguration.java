package com.hope.trading.trading_core.execution.infrastructure.configuration;

import com.hope.trading.trading_core.execution.application.pipeline.*;
import com.hope.trading.trading_core.execution.application.pipeline.recovery.*;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.execution.application.port.*;
import com.hope.trading.trading_core.execution.application.service.*;
import com.hope.trading.trading_core.execution.domain.repository.*;
import com.hope.trading.trading_core.execution.domain.service.*;
import com.hope.trading.trading_core.execution.domain.valueobject.*;
import com.hope.trading.trading_core.execution.infrastructure.adapter.*;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.application.port.TradePlanRiskPort;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import org.springframework.context.annotation.*;
import java.time.Clock;

@Configuration
public class ExecutionConfiguration {
    @Bean IdempotencyService executionIdempotencyService(){return new IdempotencyService();}
    @Bean ExecutionValidationService executionValidationService(){return new ExecutionValidationService();}
    @Bean ExecutionLifecycleService executionLifecycleService(){return new ExecutionLifecycleService();}
    @Bean RecoveryStrategyService recoveryStrategyService(){return new RecoveryStrategyService();}
    @Bean ExecutionIdGenerator executionIdGenerator(){return new ExecutionIdGenerator(){
        public ExecutionIntentId nextIntentId(){return ExecutionIntentId.newId();}
        public ExecutionAttemptId nextAttemptId(){return ExecutionAttemptId.newId();}
        public BrokerOrderId nextBrokerOrderId(){return BrokerOrderId.newId();}
    };}
    @Bean CreateExecutionIntentService createExecutionIntentService(ExecutionIntentRepositoryPort intents,
            IdempotencyService idempotency,ExecutionIdGenerator ids,ExecutionEventPublisher events,
            ExecutionMetrics metrics,Clock clock){
        return new CreateExecutionIntentService(intents,idempotency,ids,events,metrics,clock);
    }
    @Bean ValidateAndCreateService validateAndCreateService(
            RiskPersistence riskPersistence, TradePlanRiskPort tradePlans,
             BrokerAccountRepository brokerAccounts, CreateExecutionIntentService intentCreation,
             ExecutionIntentRepositoryPort intents,
              ExecutionLifecycleService lifecycle, ExecutionEventPublisher events, Clock clock,
              com.hope.trading.trading_core.challenge.application.ChallengeInstrumentCompatibilityService challengeCompatibility){
         return new ValidateAndCreateService(riskPersistence, tradePlans, brokerAccounts,
                 intentCreation, intents, lifecycle, events, clock, challengeCompatibility);
    }
    @Bean BrokerExecutionAdapter brokerExecutionAdapter(BrokerExecutionClient client){
        return new BrokerExecutionAdapter(client);
    }
    @Bean SimulatedExecutionAdapter simulatedExecutionAdapter(BrokerAccountRepository brokerAccountRepository,
            com.hope.trading.trading_core.market_data.apiClient.MarketDataClient marketDataClient){
        return new SimulatedExecutionAdapter(brokerAccountRepository, marketDataClient);
    }
    @Bean
    @Primary
    BrokerExecutionPort brokerExecutionPort(BrokerExecutionAdapter liveAdapter,
            SimulatedExecutionAdapter paperAdapter,
            BrokerAccountRepository brokerAccountRepository){
        return new RoutingBrokerExecutionAdapter(liveAdapter, paperAdapter, brokerAccountRepository);
    }
    @Bean PaperSettlementService paperSettlementService(BrokerAccountRepository brokerAccountRepository,
              AccountRepository accountRepository,
              com.hope.trading.trading_core.service.TradingCalculatorService calculator,
              com.hope.trading.trading_core.risk.application.port.TradePlanRiskPort tradePlans,
              com.hope.trading.trading_core.challenge.infrastructure.persistence.ChallengeReevaluationOutboxPersistence challengeReevaluationOutbox,
              com.hope.trading.trading_core.market_data.apiClient.MarketDataClient marketDataClient,
              com.hope.trading.trading_core.valuation.application.PaperDerivativeAccountValuationService derivativeValuation,
              com.hope.trading.trading_core.execution.application.port.TradeExecutionProvenanceStore executionProvenance){
         return new PaperSettlementService(brokerAccountRepository, accountRepository, calculator, tradePlans,
                 challengeReevaluationOutbox, marketDataClient, derivativeValuation, executionProvenance);
     }
    @Bean ExecutionFinalizationStep executionFinalizationStep(ExecutionIntentRepositoryPort intents,
            ExecutionAttemptRepositoryPort attempts, BrokerOrderRepositoryPort orders,
             ExecutionLifecycleService lifecycle, ExecutionMetrics metrics,
             PaperSettlementService paperSettlementService,
             PaperCfdSettlementService paperCfdSettlementService,
             BrokerAccountRepository brokerAccountRepository,
             TradeOutcomeService tradeOutcomeService){
         return new ExecutionFinalizationStep(intents, attempts, orders, lifecycle, metrics,
                 paperSettlementService, paperCfdSettlementService, brokerAccountRepository, tradeOutcomeService);
    }
    @Bean TradeOutcomeService tradeOutcomeService(TradeOutcomeRepositoryPort outcomes,
                                                   AccountRepository accounts) {
        return new TradeOutcomeService(outcomes, java.util.UUID::randomUUID, accounts);
    }
     @Bean DecisionHistoryService decisionHistoryService(TradeOutcomeRepositoryPort outcomes,
                                                         AccountRepository accounts,
                                                         QueryExecutionService executions,
                                                         com.hope.trading.trading_core.risk.application.port.TradePlanRiskPort tradePlans) {
         return new DecisionHistoryService(outcomes, accounts, executions, tradePlans);
     }
     @Bean ExecuteTradeService executeTradeService(ExecutionIntentRepositoryPort intents,
            ExecutionAttemptRepositoryPort attempts,BrokerOrderRepositoryPort orders,
            BrokerExecutionPort broker,ExecutionIdGenerator ids,ExecutionEventPublisher events,
             ExecutionMetrics metrics,ExecutionValidationService validation,
             IdempotencyService idempotency,ExecutionLifecycleService lifecycle,Clock clock,
             ExecutionTimeRiskRevalidationService t1Revalidation,
              ExecutionFinalizationStep executionFinalizationStep,
              com.hope.trading.trading_core.challenge.application.ChallengeExecutionAdmissionService challengeAdmission,
             T1ApprovalVerifier t1ApprovalVerifier,
              com.hope.trading.trading_core.market_data.service.MarketService marketService,
             com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository accounts){
        return new ExecuteTradeService(intents,new ExecutionValidationStep(validation,lifecycle),
                new IdempotencyVerificationStep(idempotency),
                new ExecutionAttemptCreationStep(attempts,ids),
                   new BrokerSubmissionStep(broker,intents,attempts,lifecycle,t1ApprovalVerifier,marketService,accounts,clock),
                new BrokerResponseProcessingStep(ids),
                 executionFinalizationStep,events,clock, t1Revalidation, challengeAdmission);
     }
     @Bean T1ApprovalVerifier t1ApprovalVerifier(RiskPersistence riskPersistence) {
         return (evaluationId, executionIntentId) -> riskPersistence.t1EvaluationById(evaluationId)
                 .filter(evaluation -> executionIntentId.equals(evaluation.executionIntentId()))
                 .filter(evaluation -> "COMPLETED".equals(evaluation.status()))
                 .map(RiskPersistence.T1StoredEvaluation::decision)
                 .filter(decision -> "APPROVED".equals(decision) || "APPROVED_WITH_WARNINGS".equals(decision))
                 .isPresent();
     }
    @Bean RetryExecutionService retryExecutionService(ExecutionIntentRepositoryPort intents,
            ExecutionAttemptRepositoryPort attempts,
            ExecuteTradeService execution,ExecutionEventPublisher events,ExecutionMetrics metrics,Clock clock){
        return new RetryExecutionService(intents,attempts,execution,events,metrics,clock);
    }
    @Bean RetryT1ExecutionService retryT1ExecutionService(ExecutionIntentRepositoryPort intents,
            ExecuteTradeService execution, Clock clock){
        return new RetryT1ExecutionService(intents, execution, clock);
    }
    @Bean CancelExecutionService cancelExecutionService(ExecutionIntentRepositoryPort intents,
            BrokerOrderRepositoryPort orders,BrokerExecutionPort broker,
            ExecutionEventPublisher events,ExecutionMetrics metrics,Clock clock){
        return new CancelExecutionService(intents,orders,broker,events,metrics,clock);
    }
    @Bean QueryExecutionService queryExecutionService(ExecutionIntentRepositoryPort intents){
        return new QueryExecutionService(intents);
    }
    @Bean RecoverExecutionService recoverExecutionService(ExecutionIntentRepositoryPort intents,
            ExecutionAttemptRepositoryPort attempts,BrokerOrderRepositoryPort orders,
            BrokerExecutionPort broker, BrokerAccountRepository brokerAccounts, ExecutionIdGenerator ids,RecoveryStrategyService strategies,
            ExecutionEventPublisher events,ExecutionMetrics metrics,Clock clock,
            TradeOutcomeService tradeOutcomeService){
        return new RecoverExecutionService(new RecoverableExecutionDiscoveryStep(intents),
                new ExecutionInspectionStep(attempts),new RecoveryStrategyStep(strategies),
                new BrokerReconciliationStep(broker, brokerAccounts),
                new RecoveryFinalizationStep(intents,attempts,orders,ids,tradeOutcomeService),events,metrics,clock,intents);
    }
}
