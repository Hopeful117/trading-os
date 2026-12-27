package com.hope.trading.trading_core.brokeraccount.application;

import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.risk.application.RiskProfileValidationException;
import com.hope.trading.trading_core.risk.application.RiskProfileValidator;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.tradeplanning.application.TradePlanningProfileRepository;
import com.hope.trading.trading_core.tradeplanning.application.TradePlanningProfileService;
import com.hope.trading.trading_core.tradeplanning.domain.TradePlanningProfile;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

/** Gives a connected cTrader account the default planning profile that manual Trade Plans require. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ConnectedAccountPlanningProfileProvisioner {
    private static final BigDecimal STOP_DISTANCE_PERCENT = BigDecimal.ONE;
    private static final BigDecimal TARGET_RISK_MULTIPLE = new BigDecimal("2");
    private static final Duration PLAN_VALIDITY = Duration.ofHours(1);

    private final TradePlanningProfileRepository assignedProfiles;
    private final TradePlanningProfileService planningProfiles;
    private final RiskPersistence riskPersistence;
    private final RiskProfileValidator riskProfileValidator;

    /** Never replaces an assigned profile. Missing facts are logged, and the next synchronization tries again. */
    public void ensureProfile(UUID ownerId, BrokerAccount brokerAccount, Account account) {
        if (brokerAccount.executionMode() != ExecutionMode.LIVE
                || !BrokerAccountService.CTRADER_PROVIDER.equals(brokerAccount.providerRegistrationReference())
                || assignedProfiles.findAssigned(account.getAccountId()).isPresent()) {
            return;
        }
        BigDecimal capital = account.getStartingBalance() != null
                ? account.getStartingBalance() : account.getEquity();
        var riskProfile = riskPersistence.assignedProfile(account.getAccountId()).orElse(null);
        if (capital == null || capital.signum() <= 0 || riskProfile == null) {
            log.warn("planning_profile_not_provisioned brokerAccountId={} reason={}", brokerAccount.id(),
                    riskProfile == null ? "RISK_PROFILE_MISSING" : "CAPITAL_UNAVAILABLE");
            return;
        }
        BigDecimal riskBudget;
        try {
            riskBudget = BrokerAccountService.compatibleRiskBudget(capital,
                    riskProfileValidator.validate(riskProfile, true), STOP_DISTANCE_PERCENT);
        } catch (RiskProfileValidationException invalid) {
            log.warn("planning_profile_not_provisioned brokerAccountId={} reason={}",
                    brokerAccount.id(), invalid.code());
            return;
        }
        // MARKET is the only entry type the cTrader execution adapter accepts.
        TradePlanningProfile profile = planningProfiles.create(ownerId, new TradePlanningProfileService.Values(
                riskBudget, account.getBaseCurrency(), TradePlanningProfile.EntryType.MARKET,
                TradePlanningProfile.StopStrategy.PERCENTAGE_DISTANCE, STOP_DISTANCE_PERCENT,
                TradePlanningProfile.TargetStrategy.RISK_MULTIPLE, TARGET_RISK_MULTIPLE,
                TradePlanningProfile.PlanningHorizon.INTRADAY, PLAN_VALIDITY));
        planningProfiles.assign(ownerId, account.getAccountId(), profile.id(), profile.version());
    }
}
