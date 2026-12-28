package com.hope.trading.trading_core.risk.policychange;

import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountRepository;
import com.hope.trading.trading_core.brokeraccount.domain.BrokerAccount;
import com.hope.trading.trading_core.brokeraccount.domain.ExecutionMode;
import com.hope.trading.trading_core.challenge.application.ChallengeInstanceRepository;
import com.hope.trading.trading_core.challenge.domain.ChallengeStatus;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.repository.AccountRepository;
import com.hope.trading.trading_core.risk.api.RiskProfileCatalogResponse;
import com.hope.trading.trading_core.risk.application.RiskProfileCatalogService;
import com.hope.trading.trading_core.risk.infrastructure.persistence.RiskPersistence;
import com.hope.trading.trading_core.risk.policychange.AccountRiskPolicyDtos.Change;
import com.hope.trading.trading_core.risk.policychange.AccountRiskPolicyDtos.ChangeRequest;
import com.hope.trading.trading_core.risk.policychange.AccountRiskPolicyDtos.NamedPolicy;
import com.hope.trading.trading_core.risk.policychange.AccountRiskPolicyDtos.PolicyReference;
import com.hope.trading.trading_core.risk.policychange.AccountRiskPolicyDtos.View;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lets the trader replace the risk policy of a broker-connected account (ADR-107). It only changes which
 * policy the next risk evaluations read: it starts no evaluation, no synchronization and no order.
 */
@Service
@RequiredArgsConstructor
public class AccountRiskPolicyService {
    private final BrokerAccountRepository brokerAccounts;
    private final AccountRepository accounts;
    private final ChallengeInstanceRepository challenges;
    private final RiskPersistence riskPersistence;
    private final RiskProfileCatalogService catalog;
    private final AccountRiskPolicyChangeRepository changes;
    private final Clock clock;

    @Transactional(readOnly = true)
    public View view(UUID ownerId, UUID brokerAccountId) {
        BrokerAccount brokerAccount = brokerAccounts.findByIdAndOwnerId(brokerAccountId, ownerId)
                .orElseThrow(AccountRiskPolicyService::notFound);
        return view(brokerAccount, account(ownerId, brokerAccount));
    }

    @Transactional
    public View change(UUID ownerId, UUID brokerAccountId, ChangeRequest request) {
        // The row lock makes two simultaneous changes wait for each other, so the second one sees the first.
        BrokerAccount brokerAccount = brokerAccounts.findByIdAndOwnerIdForUpdate(brokerAccountId, ownerId)
                .orElseThrow(AccountRiskPolicyService::notFound);
        Account account = account(ownerId, brokerAccount);
        if (brokerAccount.executionMode() != ExecutionMode.LIVE) {
            throw conflict("RISK_POLICY_CHANGE_NOT_SUPPORTED",
                    "The risk policy of a PAPER account cannot be changed");
        }
        if (challenges.existsByAccountIdAndStatus(account.getAccountId(), ChallengeStatus.ACTIVE)) {
            throw conflict("RISK_POLICY_SET_BY_CHALLENGE",
                    "The active challenge of this account sets its risk policy");
        }
        RiskPersistence.Profile current = assigned(account);
        if (!matches(current, request.expectedCurrent())) {
            throw conflict("RISK_POLICY_CHANGED_MEANWHILE", "The risk policy changed since it was displayed");
        }
        if (matches(current, request.newPolicy())) {
            throw conflict("RISK_POLICY_UNCHANGED", "The account already uses this risk policy");
        }
        RiskProfileCatalogResponse next = catalog.eligibleProfiles().stream()
                .filter(profile -> profile.profileId().equals(request.newPolicy().profileId())
                        && profile.semanticVersion().equals(request.newPolicy().semanticVersion()))
                .findFirst()
                .orElseThrow(() -> new AccountRiskPolicyException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "RISK_POLICY_NOT_ELIGIBLE", "This risk policy does not exist or cannot be used"));

        Instant now = clock.instant();
        AccountRiskPolicyChange change = new AccountRiskPolicyChange();
        change.id = UUID.randomUUID();
        change.accountId = account.getAccountId();
        change.brokerAccountId = brokerAccountId;
        change.previousProfileId = current.id();
        change.previousProfileSemanticVersion = current.semanticVersion();
        change.newProfileId = next.profileId();
        change.newProfileSemanticVersion = next.semanticVersion();
        change.changedByUserId = ownerId;
        change.reason = request.reason().strip();
        change.changedAt = now;
        changes.saveAndFlush(change);
        riskPersistence.replaceAssignedProfile(account.getAccountId(), next.profileId(), next.semanticVersion(),
                now, "trader-policy-change:" + change.id);
        brokerAccount.changeRiskProfile(next.profileId(), next.semanticVersion(), now);
        return view(brokerAccount, account);
    }

    private View view(BrokerAccount brokerAccount, Account account) {
        RiskPersistence.Profile current = assigned(account);
        List<Change> history = changes.findAllByAccountIdOrderByChangedAtDesc(account.getAccountId()).stream()
                .map(change -> new Change(change.id,
                        named(change.previousProfileId, change.previousProfileSemanticVersion),
                        named(change.newProfileId, change.newProfileSemanticVersion),
                        // Only the owner can change the policy, so the author is always the owner.
                        account.getUser().getUsername(), change.reason, change.changedAt))
                .toList();
        return new View(brokerAccount.id(), current.assignedAt(), catalog.describe(current), history);
    }

    private Account account(UUID ownerId, BrokerAccount brokerAccount) {
        return accounts.findByBrokerAccountId(brokerAccount.id())
                .filter(account -> account.getUser() != null && ownerId.equals(account.getUser().getUserId()))
                .orElseThrow(AccountRiskPolicyService::notFound);
    }

    private RiskPersistence.Profile assigned(Account account) {
        return riskPersistence.assignedProfile(account.getAccountId())
                .orElseThrow(() -> conflict("RISK_POLICY_MISSING", "The account has no risk policy"));
    }

    private NamedPolicy named(UUID profileId, String semanticVersion) {
        return new NamedPolicy(profileId, semanticVersion, riskPersistence.profile(profileId, semanticVersion)
                .map(RiskPersistence.Profile::policyId).orElse(null));
    }

    private static boolean matches(RiskPersistence.Profile profile, PolicyReference reference) {
        return profile.id().equals(reference.profileId())
                && profile.semanticVersion().equals(reference.semanticVersion());
    }

    private static AccountRiskPolicyException notFound() {
        return new AccountRiskPolicyException(HttpStatus.NOT_FOUND, "TRADING_ACCOUNT_NOT_FOUND",
                "Trading account was not found");
    }

    private static AccountRiskPolicyException conflict(String code, String message) {
        return new AccountRiskPolicyException(HttpStatus.CONFLICT, code, message);
    }
}
