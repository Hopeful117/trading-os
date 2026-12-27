package com.hope.trading.trading_core.brokeraccount.application;

import com.hope.trading.trading_core.helper.AccountMapper;
import com.hope.trading.trading_core.brokeraccount.api.CreateBrokerAccountRequest;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.model.Rules;
import com.hope.trading.trading_core.risk.application.RiskProfileValidator;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.repository.RulesRepository;
import com.hope.trading.trading_core.repository.UserRepository;
import com.hope.trading.trading_core.tradeplanning.application.TradePlanningProfileService;
import com.hope.trading.risk.domain.RiskTypes;
import com.hope.trading.risk.policy.EffectiveRiskRuleSet;
import com.hope.trading.risk.policy.RuleConfiguration;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

class BrokerAccountServiceTest {
    @Test
    void liveAccountCreationDoesNotDerivePaperPlanningBudget() {
        BrokerAccountRepository repository = mock(BrokerAccountRepository.class);
        AccountRepository accountRepository = mock(AccountRepository.class);
        RulesRepository rulesRepository = mock(RulesRepository.class);
        UserRepository userRepository = mock(UserRepository.class);
        RiskPersistence riskPersistence = mock(RiskPersistence.class);
        RiskProfileValidator riskProfileValidator = mock(RiskProfileValidator.class);
        TradePlanningProfileService tradePlanningProfiles = mock(TradePlanningProfileService.class);
        UUID ownerId = UUID.randomUUID();
        BrokerAccount saved = com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount.create(
                ownerId, com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider.KRAKEN,
                com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode.LIVE,
                "LIVE account", Instant.parse("2026-10-08T10:00:00Z"));
        when(repository.save(org.mockito.ArgumentMatchers.any())).thenReturn(saved);

        BrokerAccountService service = new BrokerAccountService(
                repository, accountRepository, rulesRepository, userRepository,
                mock(AccountMapper.class), Clock.fixed(Instant.parse("2026-10-08T10:00:00Z"), ZoneOffset.UTC),
                riskPersistence, riskProfileValidator, tradePlanningProfiles);

        service.create(ownerId, new CreateBrokerAccountRequest(
                com.hope.trading.trading_core.brokeraccount.domain.BrokerProvider.KRAKEN,
                "LIVE account",
                com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode.LIVE,
                null, null));

        verify(riskPersistence, never()).profile(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(riskProfileValidator, never()).validate(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.anyBoolean());
        verify(tradePlanningProfiles, never()).create(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
        verify(accountRepository, never()).save(org.mockito.ArgumentMatchers.any());
    }

    @Test
    void liveAccountKeepsTheSubmittedRiskPolicy() {
        BrokerAccountRepository repository = mock(BrokerAccountRepository.class);
        RiskPersistence riskPersistence = mock(RiskPersistence.class);
        UUID profileId = UUID.randomUUID();
        when(riskPersistence.profile(profileId, "1.0.0"))
                .thenReturn(Optional.of(mock(RiskPersistence.Profile.class)));
        when(repository.save(org.mockito.ArgumentMatchers.any())).thenAnswer(call -> call.getArgument(0));
        BrokerAccountService service = new BrokerAccountService(
                repository, mock(AccountRepository.class), mock(RulesRepository.class), mock(UserRepository.class),
                mock(AccountMapper.class), Clock.fixed(Instant.parse("2026-12-27T10:00:00Z"), ZoneOffset.UTC),
                riskPersistence, mock(RiskProfileValidator.class), mock(TradePlanningProfileService.class));

        service.create(UUID.randomUUID(), new CreateBrokerAccountRequest(
                UUID.randomUUID(), "FTMO",
                com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode.LIVE, null,
                new com.hope.trading.trading_core.brokeraccount.api.RiskProfileReference(profileId, "1.0.0")));

        verify(repository).save(org.mockito.ArgumentMatchers.argThat(account ->
                profileId.equals(account.riskProfileId())
                        && "1.0.0".equals(account.riskProfileSemanticVersion())));
    }

    @Test
    void derivesPaperRiskBudgetFromPositionRiskAndExposureLimits() {
        EffectiveRiskRuleSet riskProfile = new EffectiveRiskRuleSet(java.util.List.of(
                rule("MAX_POSITION_RISK", "0.01", RiskTypes.RuleCategory.POSITION),
                rule("MAX_EXPOSURE", "0.03", RiskTypes.RuleCategory.PORTFOLIO),
                rule("DAILY_DRAWDOWN", "0.05", RiskTypes.RuleCategory.ACCOUNT)),
                java.util.Map.of("paper-policy", "1.0.0"));

        assertThat(BrokerAccountService.compatiblePaperRiskBudget(
                new BigDecimal("10000"), riskProfile, BigDecimal.ONE))
                .isEqualByComparingTo("3");
    }

    @Test
    void refusesCrossUserAccessWithoutRevealingAccountData() {
        BrokerAccountRepository repository = mock(BrokerAccountRepository.class);
        AccountRepository accountRepository = mock(AccountRepository.class);
        RulesRepository rulesRepository = mock(RulesRepository.class);
        com.hope.trading.trading_core.helper.AccountMapper accountMapper = mock(AccountMapper.class);

        UUID accountId = UUID.randomUUID();
        when(repository.existsById(accountId)).thenReturn(true);
        when(repository.findByIdAndOwnerId(accountId, UUID.fromString("00000000-0000-0000-0000-000000000002")))
                .thenReturn(Optional.empty());

        BrokerAccountService service = new BrokerAccountService(
                repository,
                accountRepository,
                rulesRepository,
                mock(UserRepository.class),
                mock(AccountMapper.class),
                Clock.fixed(Instant.parse("2026-07-29T10:00:00Z"), ZoneOffset.UTC),
                mock(RiskPersistence.class), mock(RiskProfileValidator.class),
                mock(TradePlanningProfileService.class)
        );

        assertThrows(BrokerAccountOwnershipException.class,
                () -> service.get(UUID.fromString("00000000-0000-0000-0000-000000000002"), accountId));
    }

    private static RuleConfiguration rule(String id, String ratio, RiskTypes.RuleCategory category) {
        return new RuleConfiguration(id, "1.0.0", category, RiskTypes.RuleSeverity.BLOCKING,
                10, java.util.Map.of("maximumRatio", new BigDecimal(ratio)));
    }
}
