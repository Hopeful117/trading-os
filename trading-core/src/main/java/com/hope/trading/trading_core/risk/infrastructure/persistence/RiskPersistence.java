package com.hope.trading.trading_core.risk.infrastructure.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hope.trading.trading_core.risk.application.RiskEvaluationModels.Response;
import com.hope.trading.risk.domain.RiskValidationResult;
import com.hope.trading.risk.projection.RiskHeadroomProjection;
import com.hope.trading.trading_core.model.Account;
import com.hope.trading.trading_core.risk.margin.MarginResolutionContext;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.LockModeType;
import jakarta.persistence.Table;
import jakarta.transaction.Transactional;
import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.time.temporal.ChronoUnit;
import org.springframework.stereotype.Repository;
import org.hibernate.annotations.Immutable;

@Repository
public class RiskPersistence {
    private final EntityManager entityManager;
    private final ObjectMapper mapper;

    public RiskPersistence(EntityManager entityManager, ObjectMapper mapper) {
        this.entityManager = entityManager;
        this.mapper = mapper;
    }

    public Optional<StoredEvaluation> evaluation(UUID actorId, String key) {
        return evaluation(actorId, key, "PRE_TRADE");
    }

    public Optional<StoredEvaluation> preflightEvaluation(UUID actorId, String key) {
        return evaluation(actorId, key, "PREFLIGHT");
    }

    public Optional<StoredEvaluation> latestRejectedPreflight(UUID actorId, UUID tradePlanId,
                                                               long tradePlanVersion, UUID accountId) {
        return entityManager.createQuery("select e from RiskEvaluationEntity e where e.actorId=:actor "
                        + "and e.tradePlanId=:plan and e.tradePlanVersion=:version and e.accountId=:account "
                        + "and e.evaluationMode='PREFLIGHT' order by e.requestedAt desc",
                        RiskEvaluationEntity.class)
                .setParameter("actor", actorId).setParameter("plan", tradePlanId)
                .setParameter("version", tradePlanVersion).setParameter("account", accountId)
                .setMaxResults(1).getResultStream().findFirst()
                .map(e -> new StoredEvaluation(e.id, e.tradePlanId, e.tradePlanVersion, e.accountId,
                        e.status, e.decision, read(e.responsePayload, Response.class), e.evaluationMode));
    }

    /** Preflights are left out: only an official evaluation is a risk result of the plan. */
    public Optional<StoredEvaluation> latestEvaluation(UUID actorId, UUID tradePlanId, long tradePlanVersion) {
        return entityManager.createQuery("select e from RiskEvaluationEntity e where e.actorId=:actor "
                        + "and e.tradePlanId=:plan and e.tradePlanVersion=:version "
                        + "and e.evaluationMode='PRE_TRADE' order by e.requestedAt desc",
                        RiskEvaluationEntity.class)
                .setParameter("actor", actorId).setParameter("plan", tradePlanId)
                .setParameter("version", tradePlanVersion)
                .setMaxResults(1).getResultStream().findFirst()
                .map(e -> new StoredEvaluation(e.id, e.tradePlanId, e.tradePlanVersion, e.accountId,
                        e.status, e.decision, read(e.responsePayload, Response.class), e.evaluationMode));
    }

    /**
     * The approval a plan version is linked to. Market Intelligence links the first approval it receives
     * and refuses any other, so a delivered approval comes before one that is still waiting.
     */
    public Optional<StoredEvaluation> linkedApproval(UUID actorId, UUID tradePlanId, long tradePlanVersion) {
        return entityManager.createQuery("select e from RiskEvaluationEntity e, RiskAcknowledgmentOutboxEntity a "
                        + "where a.evaluationId=e.id and e.actorId=:actor and e.tradePlanId=:plan "
                        + "and e.tradePlanVersion=:version and e.evaluationMode='PRE_TRADE' "
                        + "order by case when a.status='DELIVERED' then 0 else 1 end, e.requestedAt",
                        RiskEvaluationEntity.class)
                .setParameter("actor", actorId).setParameter("plan", tradePlanId)
                .setParameter("version", tradePlanVersion)
                .setMaxResults(1).getResultStream().findFirst()
                .map(e -> new StoredEvaluation(e.id, e.tradePlanId, e.tradePlanVersion, e.accountId,
                        e.status, e.decision, read(e.responsePayload, Response.class), e.evaluationMode));
    }

    private Optional<StoredEvaluation> evaluation(UUID actorId, String key, String mode) {
        return entityManager.createQuery("select e from RiskEvaluationEntity e where e.actorId=:actor and e.idempotencyKey=:key and e.evaluationMode=:mode",
                        RiskEvaluationEntity.class).setParameter("actor", actorId).setParameter("key", key)
                .setParameter("mode", mode)
                .getResultStream().findFirst().map(e -> new StoredEvaluation(e.id, e.tradePlanId,
                        e.tradePlanVersion, e.accountId, e.status, e.decision,
                        read(e.responsePayload, Response.class), e.evaluationMode));
    }

    public Optional<AccountConfiguration> configuration(UUID accountId) {
        AccountRiskConfigurationEntity value = entityManager.find(AccountRiskConfigurationEntity.class, accountId);
        Account account = entityManager.find(Account.class, accountId);
        if (value == null || account == null
                || (account.getBrokerAccountId() != null
                && !account.getBrokerAccountId().equals(value.brokerAccountId))) {
            return Optional.empty();
        }
        return Optional.of(new AccountConfiguration(value.accountId,
                value.brokerAccountId, value.riskTimeZone, value.reportingCurrency, value.portfolioId,
                value.riskDayResetTime));
    }

    public Optional<Profile> assignedProfile(UUID accountId) {
        AccountRiskProfileAssignmentEntity assignment = entityManager.find(AccountRiskProfileAssignmentEntity.class, accountId);
        if (assignment == null) return Optional.empty();
        RiskProfileEntity profile = entityManager.find(RiskProfileEntity.class,
                new ProfileKey(assignment.profileId, assignment.profileSemanticVersion));
        if (profile == null) return Optional.empty();
        return Optional.of(profile(profile, assignment.assignedAt, assignment.provenance));
    }

    public Optional<Profile> profile(UUID profileId, String semanticVersion) {
        RiskProfileEntity profile = entityManager.find(RiskProfileEntity.class,
                new ProfileKey(profileId, semanticVersion));
        return profile == null ? Optional.empty() : Optional.of(profile(profile, null, null));
    }

    public List<Profile> profiles() {
        return entityManager.createQuery("select e from RiskProfileEntity e order by e.createdAt desc, e.id, e.semanticVersion",
                        RiskProfileEntity.class)
                .getResultList().stream()
                .map(e -> profile(e, null, null))
                .toList();
    }

    @Transactional
    public void configuration(UUID accountId, UUID brokerAccountId, String riskTimeZone,
                              String reportingCurrency, UUID portfolioId) {
        configuration(accountId, brokerAccountId, riskTimeZone, reportingCurrency, portfolioId, "00:00");
    }

    @Transactional
    public void configuration(UUID accountId, UUID brokerAccountId, String riskTimeZone,
                              String reportingCurrency, UUID portfolioId, String riskDayResetTime) {
        ZoneId.of(riskTimeZone);
        LocalTime.parse(riskDayResetTime);
        AccountRiskConfigurationEntity value = new AccountRiskConfigurationEntity();
        value.accountId = accountId;
        value.brokerAccountId = brokerAccountId;
        value.riskTimeZone = riskTimeZone;
        value.reportingCurrency = reportingCurrency;
        value.portfolioId = portfolioId;
        value.riskDayResetTime = LocalTime.parse(riskDayResetTime).toString();
        entityManager.persist(value);
        entityManager.flush();
    }

    @Transactional
    public void assignProfile(UUID accountId, UUID profileId, String semanticVersion,
                              Instant assignedAt, String provenance) {
        if (assignedAt == null || provenance == null || provenance.isBlank()) {
            throw new IllegalArgumentException("Profile assignment provenance is required");
        }
        if (entityManager.find(RiskProfileEntity.class, new ProfileKey(profileId, semanticVersion)) == null) {
            throw new IllegalArgumentException("Risk profile does not exist");
        }
        AccountRiskProfileAssignmentEntity value = new AccountRiskProfileAssignmentEntity();
        value.accountId = accountId;
        value.profileId = profileId;
        value.profileSemanticVersion = semanticVersion;
        value.assignedAt = assignedAt;
        value.provenance = provenance;
        entityManager.persist(value);
        entityManager.flush();
    }

    /** The caller keeps the trace of the previous policy and holds the lock of the broker account. */
    @Transactional
    public void replaceAssignedProfile(UUID accountId, UUID profileId, String semanticVersion,
                                       Instant assignedAt, String provenance) {
        AccountRiskProfileAssignmentEntity value =
                entityManager.find(AccountRiskProfileAssignmentEntity.class, accountId);
        if (value == null) {
            throw new IllegalStateException("Account has no assigned risk profile");
        }
        value.profileId = profileId;
        value.profileSemanticVersion = semanticVersion;
        value.assignedAt = assignedAt;
        value.provenance = provenance;
        entityManager.flush();
    }

    private Profile profile(RiskProfileEntity profile, Instant assignedAt, String assignmentProvenance) {
        List<ProfileRule> rules = entityManager.createQuery(
                        "select r from RiskProfileRuleEntity r where r.profileId=:id and r.profileSemanticVersion=:version",
                        RiskProfileRuleEntity.class).setParameter("id", profile.id)
                .setParameter("version", profile.semanticVersion).getResultList().stream()
                .map(r -> new ProfileRule(r.ruleId, r.ruleVersion, r.category, r.severity,
                        r.priority, r.maximumRatio, r.provenance, r.breachBoundary)).toList();
        return new Profile(profile.id, profile.semanticVersion, profile.policyId,
                profile.policyVersion, profile.authority, profile.createdAt, profile.provenance,
                assignedAt, assignmentProvenance, rules);
    }

    public long component(UUID evaluationId, String type, String sourceVersion,
                          Instant capturedAt, String payload) {
        RiskComponentSnapshotEntity entity = new RiskComponentSnapshotEntity();
        entity.evaluationId = evaluationId; entity.componentType = type; entity.sourceVersion = sourceVersion;
        entity.capturedAt = capturedAt; entity.payloadSchemaVersion = 1; entity.payload = payload;
        entityManager.persist(entity); entityManager.flush();
        return entity.version;
    }

    public long context(UUID evaluationId, Instant capturedAt, String payload) {
        RiskContextSnapshotEntity entity = new RiskContextSnapshotEntity();
        entity.evaluationId = evaluationId; entity.capturedAt = capturedAt;
        entity.payloadSchemaVersion = 1; entity.payload = payload;
        entityManager.persist(entity); entityManager.flush();
        return entity.version;
    }

    /** Reads the structured PAPER margin context captured in the T0 evidence snapshot. */
    public Optional<MarginResolutionContext> marginContext(UUID evaluationId) {
        RiskContextSnapshotEntity entity = entityManager.createQuery(
                        "select e from RiskContextSnapshotEntity e where e.evaluationId=:evaluation",
                        RiskContextSnapshotEntity.class).setParameter("evaluation", evaluationId)
                .getResultStream().findFirst().orElse(null);
        if (entity == null || entity.payload == null) return Optional.empty();
        try {
            var root = mapper.readTree(entity.payload);
            var value = root.path("provenance").path("marginContext");
            return value.isMissingNode() ? Optional.empty() : Optional.of(mapper.treeToValue(value, MarginResolutionContext.class));
        } catch (Exception unreadable) {
            return Optional.empty();
        }
    }

    @Transactional
    public Baseline baseline(UUID accountId, LocalDate riskDay, Instant startsAt, Instant endsAt,
                             String currency, BigDecimal amount, String payload) {
        if (entityManager.find(Account.class, accountId) == null) {
            throw new IllegalStateException("Account does not exist for risk-day baseline");
        }
        if (entityManager.find(AccountRiskConfigurationEntity.class, accountId,
                LockModeType.PESSIMISTIC_WRITE) == null) {
            throw new IllegalStateException("Account risk configuration does not exist for risk-day baseline");
        }
        Optional<RiskDayBaselineEntity> existing = entityManager.createQuery(
                        "select b from RiskDayBaselineEntity b where b.accountId=:account and b.riskDay=:day",
                        RiskDayBaselineEntity.class).setParameter("account", accountId)
                .setParameter("day", riskDay).getResultStream().findFirst();
        if (existing.isPresent()) return baseline(existing.get());
        RiskDayBaselineEntity entity = new RiskDayBaselineEntity();
        entity.accountId = accountId; entity.riskDay = riskDay; entity.startsAt = startsAt; entity.endsAt = endsAt;
        entity.reportingCurrency = currency; entity.amount = amount; entity.payloadSchemaVersion = 1; entity.payload = payload;
        entityManager.persist(entity); entityManager.flush();
        return baseline(entity);
    }

    private Baseline baseline(RiskDayBaselineEntity entity) {
        return new Baseline(entity.version, entity.amount, entity.reportingCurrency, entity.startsAt,
                entity.endsAt, entity.payloadSchemaVersion, entity.payload);
    }

    public void evaluation(UUID id, UUID actorId, String key, UUID tradePlanId, long tradePlanVersion,
                           UUID accountId, Instant requestedAt, String status, String decision,
                           Long contextVersion, Object officialResult, Response response) {
        evaluation(id, actorId, key, tradePlanId, tradePlanVersion, accountId, requestedAt, status, decision,
                contextVersion, officialResult, response, "PRE_TRADE");
    }

    public void evaluation(UUID id, UUID actorId, String key, UUID tradePlanId, long tradePlanVersion,
                           UUID accountId, Instant requestedAt, String status, String decision,
                           Long contextVersion, Object officialResult, Response response, String evaluationMode) {
        RiskEvaluationEntity entity = new RiskEvaluationEntity();
        entity.id = id; entity.actorId = actorId; entity.idempotencyKey = key;
        entity.tradePlanId = tradePlanId; entity.tradePlanVersion = tradePlanVersion; entity.accountId = accountId;
        entity.requestedAt = requestedAt; entity.status = status; entity.decision = decision;
        entity.evaluationMode = evaluationMode;
        entity.contextSnapshotVersion = contextVersion; entity.resultSchemaVersion = 1;
        entity.resultPayload = write(officialResult); entity.responseSchemaVersion = 1;
        entity.responsePayload = write(response); entityManager.persist(entity); entityManager.flush();
    }

    public void accountMonitoringEvaluation(UUID id, UUID actorId, String key, UUID accountId,
                                             Instant requestedAt, String status, String decision,
                                             Long contextVersion, Object officialResult,
                                             java.math.BigDecimal dailyReferenceBalance,
                                             RiskHeadroomProjection headroom) {
        if (entityManager.createQuery("select e.id from RiskEvaluationEntity e where e.actorId=:actor and e.idempotencyKey=:key",
                        UUID.class).setParameter("actor", actorId).setParameter("key", key)
                .getResultStream().findFirst().isPresent()) {
            return;
        }
        RiskEvaluationEntity entity = new RiskEvaluationEntity();
        entity.id = id;
        entity.actorId = actorId;
        entity.idempotencyKey = key;
        entity.accountId = accountId;
        entity.requestedAt = requestedAt;
        entity.status = status;
        entity.decision = decision;
        entity.evaluationMode = "ACCOUNT_MONITORING";
        entity.contextSnapshotVersion = contextVersion;
        entity.dailyReferenceBalance = dailyReferenceBalance;
        headroom.dailyLoss().ifPresent(value -> {
            entity.dailyLossLimit = value.limit().amount();
            entity.dailyLossUsed = value.used().amount();
            entity.dailyLossRemaining = value.remaining().amount();
        });
        headroom.totalLoss().ifPresent(value -> {
            entity.totalDrawdownLimit = value.limit().amount();
            entity.totalDrawdownUsed = value.used().amount();
            entity.totalDrawdownRemaining = value.remaining().amount();
        });
        entity.resultSchemaVersion = 1;
        entity.resultPayload = write(officialResult);
        entity.responseSchemaVersion = 1;
        entity.responsePayload = write(java.util.Map.of(
                "evaluationId", id,
                "accountId", accountId,
                "evaluationMode", "ACCOUNT_MONITORING",
                "status", status,
                "decision", decision == null ? "" : decision));
        entityManager.persist(entity);
        entityManager.flush();
    }

    public void accountMonitoringEvaluation(UUID id, UUID actorId, String key, UUID accountId,
                                             Instant requestedAt, String status, String decision,
                                             Long contextVersion, Object officialResult) {
        accountMonitoringEvaluation(id, actorId, key, accountId, requestedAt, status, decision,
                contextVersion, officialResult, null,
                new RiskHeadroomProjection(java.util.Optional.empty(), java.util.Optional.empty()));
    }

    public void acknowledgment(UUID evaluationId, UUID tradePlanId, long tradePlanVersion,
                               String decision, Instant evaluatedAt, Instant now) {
        RiskAcknowledgmentOutboxEntity entity = new RiskAcknowledgmentOutboxEntity();
        entity.evaluationId = evaluationId; entity.tradePlanId = tradePlanId;
        entity.tradePlanVersion = tradePlanVersion; entity.decision = decision;
        entity.evaluatedAt = evaluatedAt; entity.status = "PENDING"; entity.attemptCount = 0;
        entity.nextAttemptAt = now; entity.createdAt = now; entity.updatedAt = now;
        entityManager.persist(entity); entityManager.flush();
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public Optional<AcknowledgmentDelivery> claimAcknowledgment(UUID evaluationId, Instant now,
                                                                 boolean ignoreSchedule) {
        Optional<RiskAcknowledgmentOutboxEntity> found = entityManager.createQuery(
                        "select a from RiskAcknowledgmentOutboxEntity a where a.evaluationId=:evaluation", RiskAcknowledgmentOutboxEntity.class)
                .setParameter("evaluation", evaluationId).setLockMode(LockModeType.PESSIMISTIC_WRITE)
                .getResultStream().findFirst();
        if (found.isEmpty()) return Optional.empty();
        RiskAcknowledgmentOutboxEntity entity = found.get();
        boolean expiredClaim = "PROCESSING".equals(entity.status)
                && entity.leaseUntil != null && !entity.leaseUntil.isAfter(now);
        boolean due = entity.nextAttemptAt == null || !entity.nextAttemptAt.isAfter(now);
        if ("DELIVERED".equals(entity.status) || (!expiredClaim && "PROCESSING".equals(entity.status))
                || (!ignoreSchedule && !due)) return Optional.empty();
        UUID token = UUID.randomUUID();
        entity.status = "PROCESSING"; entity.claimToken = token;
        entity.leaseUntil = now.plus(1, ChronoUnit.MINUTES); entity.attemptCount++;
        entity.updatedAt = now; entityManager.flush();
        return Optional.of(new AcknowledgmentDelivery(entity.evaluationId, entity.tradePlanId,
                entity.tradePlanVersion, entity.decision, entity.evaluatedAt, token));
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void acknowledgmentDelivered(UUID evaluationId, UUID token, Instant now) {
        RiskAcknowledgmentOutboxEntity entity = claimedAcknowledgment(evaluationId, token);
        if (entity == null) return;
        entity.status = "DELIVERED"; entity.deliveredAt = now; entity.nextAttemptAt = null;
        entity.claimToken = null; entity.leaseUntil = null; entity.lastError = null; entity.updatedAt = now;
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void acknowledgmentFailed(UUID evaluationId, UUID token, Instant now, String error) {
        RiskAcknowledgmentOutboxEntity entity = claimedAcknowledgment(evaluationId, token);
        if (entity == null) return;
        long delaySeconds = Math.min(300, 1L << Math.min(entity.attemptCount, 8));
        entity.status = "PENDING"; entity.nextAttemptAt = now.plusSeconds(delaySeconds);
        entity.claimToken = null; entity.leaseUntil = null;
        entity.lastError = error == null ? "Remote acknowledgment failed" : error.substring(0, Math.min(500, error.length()));
        entity.updatedAt = now;
    }

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public List<UUID> dueAcknowledgments(Instant now, int limit) {
        return entityManager.createQuery("select a.evaluationId from RiskAcknowledgmentOutboxEntity a "
                        + "where (a.status='PENDING' and a.nextAttemptAt<=:now) "
                        + "or (a.status='PROCESSING' and a.leaseUntil<=:now) order by a.nextAttemptAt", UUID.class)
                .setParameter("now", now).setMaxResults(limit).getResultList();
    }

    private RiskAcknowledgmentOutboxEntity claimedAcknowledgment(UUID evaluationId, UUID token) {
        RiskAcknowledgmentOutboxEntity entity = entityManager.find(RiskAcknowledgmentOutboxEntity.class,
                evaluationId, LockModeType.PESSIMISTIC_WRITE);
        return entity != null && "PROCESSING".equals(entity.status) && token.equals(entity.claimToken) ? entity : null;
    }

    public String write(Object value) {
        try { return mapper.writeValueAsString(value); }
        catch (Exception failure) { throw new IllegalStateException("Risk provenance serialization failed", failure); }
    }

    private <T> T read(String value, Class<T> type) {
        try { return mapper.readValue(value, type); }
        catch (Exception failure) { throw new IllegalStateException("Stored risk evaluation is unreadable", failure); }
    }

    public Optional<StoredEvaluation> evaluationById(UUID evaluationId) {
        RiskEvaluationEntity e = entityManager.find(RiskEvaluationEntity.class, evaluationId);
        if (e == null) return Optional.empty();
        Response response = ("PRE_TRADE".equals(e.evaluationMode) || "PREFLIGHT".equals(e.evaluationMode))
                ? read(e.responsePayload, Response.class) : null;
        return Optional.of(new StoredEvaluation(e.id, e.tradePlanId, e.tradePlanVersion,
                e.accountId, e.status, e.decision, response, e.evaluationMode));
    }

    public Optional<MonitoringState> monitoringState(UUID challengeId) {
        return Optional.ofNullable(entityManager.find(ChallengeMonitoringStateEntity.class, challengeId))
                .map(state -> new MonitoringState(state.recordedSignature, state.recordedAt));
    }

    /** Replaces the latest check of a challenge. It is a value to display, never evidence (ADR-112). */
    public void saveMonitoringState(UUID challengeId, UUID evaluationId, Instant evaluatedAt,
                                    RiskValidationResult result, BigDecimal dailyReferenceBalance,
                                    RiskHeadroomProjection headroom,
                                    java.math.BigDecimal estimatedEquity, String signature, boolean recorded) {
        ChallengeMonitoringStateEntity state = entityManager.find(ChallengeMonitoringStateEntity.class, challengeId);
        boolean first = state == null;
        if (first) {
            state = new ChallengeMonitoringStateEntity();
            state.challengeId = challengeId;
        }
        state.evaluationId = evaluationId;
        state.evaluatedAt = evaluatedAt;
        state.status = result.evaluationStatus().name();
        state.decision = result.decision().map(Enum::name).orElse(null);
        state.dailyReferenceBalance = dailyReferenceBalance;
        var daily = headroom.dailyLoss().orElse(null);
        state.dailyLossLimit = daily == null ? null : daily.limit().amount();
        state.dailyLossUsed = daily == null ? null : daily.used().amount();
        state.dailyLossRemaining = daily == null ? null : daily.remaining().amount();
        var total = headroom.totalLoss().orElse(null);
        state.totalDrawdownLimit = total == null ? null : total.limit().amount();
        state.totalDrawdownUsed = total == null ? null : total.used().amount();
        state.totalDrawdownRemaining = total == null ? null : total.remaining().amount();
        state.estimatedEquity = estimatedEquity;
        state.resultPayload = write(result);
        if (recorded) {
            state.recordedSignature = signature;
            state.recordedAt = evaluatedAt;
        }
        if (first) entityManager.persist(state);
        entityManager.flush();
    }

    /** The latest check, or the latest recorded evaluation for a challenge not checked since the state exists. */
    public Optional<AccountMonitoringEvaluation> latestAccountMonitoringEvaluation(UUID accountId, UUID challengeId,
                                                                                   Instant startedAt, Instant freshSince,
                                                                                   Instant asOf) {
        ChallengeMonitoringStateEntity state = entityManager.find(ChallengeMonitoringStateEntity.class, challengeId);
        if (state != null && !state.evaluatedAt.isBefore(startedAt) && !state.evaluatedAt.isBefore(freshSince)
                && !state.evaluatedAt.isAfter(asOf)) {
            return monitoringEvaluation(accountId, state);
        }
        return entityManager.createQuery("select e from RiskEvaluationEntity e where e.accountId=:account "
                        + "and e.evaluationMode='ACCOUNT_MONITORING' and e.idempotencyKey like :key "
                        + "and e.requestedAt>=:startedAt and e.requestedAt>=:freshSince "
                        + "and e.requestedAt<=:asOf order by e.requestedAt desc",
                        RiskEvaluationEntity.class)
                .setParameter("account", accountId)
                .setParameter("key", "challenge:" + challengeId + ":account:%")
                .setParameter("startedAt", startedAt).setParameter("freshSince", freshSince)
                .setParameter("asOf", asOf)
                .setMaxResults(1).getResultStream().findFirst()
                .flatMap(this::monitoringEvaluation);
    }

    /** Balance at the start of a risk day, as an evaluation of the same day already established it. */
    public Optional<java.math.BigDecimal> monitoredDayStartBalance(UUID accountId, UUID challengeId, Instant dayStart) {
        return entityManager.createQuery("select e.dailyReferenceBalance from RiskEvaluationEntity e "
                        + "where e.accountId=:account and e.evaluationMode='ACCOUNT_MONITORING' "
                        + "and e.idempotencyKey like :key and e.requestedAt>=:dayStart "
                        + "and e.dailyReferenceBalance is not null order by e.requestedAt desc",
                        java.math.BigDecimal.class)
                .setParameter("account", accountId)
                .setParameter("key", "challenge:" + challengeId + ":account:%")
                .setParameter("dayStart", dayStart)
                .setMaxResults(1).getResultStream().findFirst();
    }

    private Optional<AccountMonitoringEvaluation> monitoringEvaluation(UUID accountId,
                                                                      ChallengeMonitoringStateEntity e) {
        try {
            return Optional.of(new AccountMonitoringEvaluation(e.evaluationId, accountId, e.evaluatedAt, e.status,
                    e.decision, e.dailyReferenceBalance, e.dailyLossLimit, e.dailyLossUsed,
                    e.dailyLossRemaining, e.totalDrawdownLimit, e.totalDrawdownUsed,
                    e.totalDrawdownRemaining, read(e.resultPayload, RiskValidationResult.class), e.estimatedEquity));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private Optional<AccountMonitoringEvaluation> monitoringEvaluation(RiskEvaluationEntity e) {
        try {
            return Optional.of(new AccountMonitoringEvaluation(e.id, e.accountId, e.requestedAt, e.status,
                    e.decision, e.dailyReferenceBalance, e.dailyLossLimit, e.dailyLossUsed,
                    e.dailyLossRemaining, e.totalDrawdownLimit, e.totalDrawdownUsed,
                    e.totalDrawdownRemaining, read(e.resultPayload,
                    com.hope.trading.risk.domain.RiskValidationResult.class), null));
        } catch (RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    public void t1Evaluation(UUID id, UUID executionIntentId, UUID t0EvaluationId, UUID accountId,
                             Instant evaluatedAt, String status, String decision, String unavailableReasonCode,
                             Integer resultSchemaVersion, Object officialResult, String responsePayload,
                             Instant createdAt) {
        RiskEvaluationT1Entity entity = new RiskEvaluationT1Entity();
        entity.id = id; entity.executionIntentId = executionIntentId; entity.t0EvaluationId = t0EvaluationId;
        entity.accountId = accountId; entity.evaluatedAt = evaluatedAt; entity.status = status;
        entity.decision = decision; entity.unavailableReasonCode = unavailableReasonCode;
        entity.resultSchemaVersion = resultSchemaVersion;
        entity.resultPayload = officialResult == null ? null : write(officialResult);
        entity.responseSchemaVersion = 1;
        entity.responsePayload = responsePayload;
        entity.createdAt = createdAt;
        entityManager.persist(entity); entityManager.flush();
    }

    public Optional<T1StoredEvaluation> t1EvaluationById(UUID evaluationId) {
        RiskEvaluationT1Entity e = entityManager.find(RiskEvaluationT1Entity.class, new T1EvaluationKey(evaluationId));
        if (e == null) return Optional.empty();
        return Optional.of(new T1StoredEvaluation(e.id, e.executionIntentId, e.t0EvaluationId, e.accountId,
                e.status, e.decision, e.unavailableReasonCode, e.resultSchemaVersion, e.resultPayload,
                e.responseSchemaVersion, e.responsePayload, e.evaluatedAt, e.createdAt));
    }

    public List<T1StoredEvaluation> t1EvaluationsByIntentId(UUID executionIntentId) {
        return entityManager.createQuery("select e from RiskEvaluationT1Entity e where e.executionIntentId=:intent",
                        RiskEvaluationT1Entity.class).setParameter("intent", executionIntentId)
                .getResultList().stream().map(e -> new T1StoredEvaluation(e.id, e.executionIntentId, e.t0EvaluationId,
                        e.accountId, e.status, e.decision, e.unavailableReasonCode, e.resultSchemaVersion,
                        e.resultPayload, e.responseSchemaVersion, e.responsePayload, e.evaluatedAt, e.createdAt))
                .toList();
    }

    public record MonitoringState(String recordedSignature, Instant recordedAt) { }

    public record StoredEvaluation(UUID id, UUID tradePlanId, Long tradePlanVersion,
                                   UUID accountId, String status, String decision,
                                   Response response, String evaluationMode) {
        public StoredEvaluation(UUID id, UUID tradePlanId, long tradePlanVersion,
                                UUID accountId, String status, String decision, Response response) {
            this(id, tradePlanId, tradePlanVersion, accountId, status, decision, response, "PRE_TRADE");
        }
    }
    public record AccountMonitoringEvaluation(UUID id, UUID accountId, Instant evaluatedAt,
                                              String status, String decision,
                                              java.math.BigDecimal dailyReferenceBalance,
                                              java.math.BigDecimal dailyLossLimit,
                                              java.math.BigDecimal dailyLossUsed,
                                              java.math.BigDecimal dailyLossRemaining,
                                              java.math.BigDecimal totalDrawdownLimit,
                                              java.math.BigDecimal totalDrawdownUsed,
                                              java.math.BigDecimal totalDrawdownRemaining,
                                              com.hope.trading.risk.domain.RiskValidationResult result,
                                              /* Set only when the equity of the check is an estimate. */
                                              java.math.BigDecimal estimatedEquity) { }
    public record AcknowledgmentDelivery(UUID evaluationId, UUID tradePlanId, long tradePlanVersion,
                                         String decision, Instant evaluatedAt, UUID claimToken) { }
    public record AccountConfiguration(UUID accountId, UUID brokerAccountId, String riskTimeZone,
                                       String reportingCurrency, UUID portfolioId,
                                       String riskDayResetTime) {
        public AccountConfiguration(UUID accountId, UUID brokerAccountId, String riskTimeZone,
                                    String reportingCurrency, UUID portfolioId) {
            this(accountId, brokerAccountId, riskTimeZone, reportingCurrency, portfolioId, "00:00");
        }
    }
    public record Baseline(long version, BigDecimal amount, String reportingCurrency,
                           Instant startsAt, Instant endsAt, int payloadSchemaVersion, String payload) { }
    public record Profile(UUID id, String semanticVersion, String policyId, String policyVersion,
                          String authority, Instant createdAt, String provenance,
                          Instant assignedAt, String assignmentProvenance, List<ProfileRule> rules) { }
    public record ProfileRule(String ruleId, String ruleVersion, String category, String severity,
                              int priority, BigDecimal maximumRatio, String provenance,
                              String breachBoundary) {
        public ProfileRule(String ruleId, String ruleVersion, String category, String severity,
                           int priority, BigDecimal maximumRatio, String provenance) {
            this(ruleId, ruleVersion, category, severity, priority, maximumRatio, provenance, "INCLUSIVE");
        }
    }

    public record ProfileKey(UUID id, String semanticVersion) implements Serializable { }
    public record ProfileRuleKey(UUID profileId, String profileSemanticVersion, String ruleId) implements Serializable { }
    public record T1EvaluationKey(UUID id) implements Serializable { }
    public record T1StoredEvaluation(UUID id, UUID executionIntentId, UUID t0EvaluationId, UUID accountId,
                                     String status, String decision, String unavailableReasonCode,
                                     int resultSchemaVersion, String resultPayload,
                                     int responseSchemaVersion, String responsePayload,
                                     Instant evaluatedAt, Instant createdAt) { }
}

@Entity(name = "RiskProfileEntity") @Table(name = "risk_profile")
@IdClass(RiskPersistence.ProfileKey.class)
@Immutable
class RiskProfileEntity {
    @Id UUID id; @Id @Column(name="semantic_version", length=64) String semanticVersion;
    @Column(name="policy_id", nullable=false, length=160) String policyId;
    @Column(name="policy_version", nullable=false, length=64) String policyVersion;
    @Column(nullable=false, length=32) String authority;
    @Column(name="created_at", nullable=false) Instant createdAt;
    @Column(nullable=false, columnDefinition="text") String provenance;
}

@Entity(name = "RiskProfileRuleEntity") @Table(name = "risk_profile_rule")
@IdClass(RiskPersistence.ProfileRuleKey.class)
@Immutable
class RiskProfileRuleEntity {
    @Id @Column(name="profile_id") UUID profileId;
    @Id @Column(name="profile_semantic_version", length=64) String profileSemanticVersion;
    @Id @Column(name="rule_id", length=80) String ruleId;
    @Column(name="rule_version", nullable=false, length=64) String ruleVersion;
    @Column(nullable=false, length=32) String category;
    @Column(nullable=false, length=32) String severity;
    @Column(nullable=false) int priority;
    @Column(name="maximum_ratio", nullable=false, precision=30, scale=12) BigDecimal maximumRatio;
    @Column(nullable=false, columnDefinition="text") String provenance;
    @Column(name="breach_boundary", nullable=false, length=16) String breachBoundary;
}

@Entity(name = "AccountRiskConfigurationEntity") @Table(name = "account_risk_configuration")
class AccountRiskConfigurationEntity {
    @Id @Column(name="account_id") UUID accountId;
    @Column(name="broker_account_id", nullable=false, unique=true) UUID brokerAccountId;
    @Column(name="risk_time_zone", nullable=false, length=80) String riskTimeZone;
    @Column(name="risk_day_reset_time", nullable=false, length=5) String riskDayResetTime;
    @Column(name="reporting_currency", nullable=false, length=16) String reportingCurrency;
    @Column(name="portfolio_id", nullable=false, unique=true) UUID portfolioId;
}

@Entity(name = "AccountRiskProfileAssignmentEntity") @Table(name = "account_risk_profile_assignment")
class AccountRiskProfileAssignmentEntity {
    @Id @Column(name="account_id") UUID accountId;
    @Column(name="profile_id", nullable=false) UUID profileId;
    @Column(name="profile_semantic_version", nullable=false, length=64) String profileSemanticVersion;
    @Column(name="assigned_at", nullable=false) Instant assignedAt;
    @Column(nullable=false, columnDefinition="text") String provenance;
}

@Entity(name = "RiskDayBaselineEntity") @Table(name = "risk_day_baseline")
@Immutable
class RiskDayBaselineEntity {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) long version;
    @Column(name="account_id", nullable=false) UUID accountId; @Column(name="risk_day", nullable=false) LocalDate riskDay;
    @Column(name="starts_at", nullable=false) Instant startsAt; @Column(name="ends_at", nullable=false) Instant endsAt;
    @Column(name="reporting_currency", nullable=false, length=16) String reportingCurrency;
    @Column(nullable=false, precision=30, scale=12) BigDecimal amount;
    @Column(name="payload_schema_version", nullable=false) int payloadSchemaVersion;
    @Column(nullable=false, columnDefinition="text") String payload;
}

@Entity(name = "RiskComponentSnapshotEntity") @Table(name = "risk_component_snapshot")
@Immutable
class RiskComponentSnapshotEntity {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) long version;
    @Column(name="evaluation_id", nullable=false) UUID evaluationId;
    @Column(name="component_type", nullable=false, length=32) String componentType;
    @Column(name="source_version", nullable=false, length=160) String sourceVersion;
    @Column(name="captured_at", nullable=false) Instant capturedAt;
    @Column(name="payload_schema_version", nullable=false) int payloadSchemaVersion;
    @Column(nullable=false, columnDefinition="text") String payload;
}

@Entity(name = "RiskContextSnapshotEntity") @Table(name = "risk_context_snapshot")
@Immutable
class RiskContextSnapshotEntity {
    @Id @GeneratedValue(strategy=GenerationType.IDENTITY) long version;
    @Column(name="evaluation_id", nullable=false, unique=true) UUID evaluationId;
    @Column(name="captured_at", nullable=false) Instant capturedAt;
    @Column(name="payload_schema_version", nullable=false) int payloadSchemaVersion;
    @Column(nullable=false, columnDefinition="text") String payload;
}

@Entity(name = "RiskEvaluationEntity") @Table(name = "risk_evaluation")
@Immutable
class RiskEvaluationEntity {
    @Id UUID id; @Column(name="actor_id", nullable=false) UUID actorId;
    @Column(name="idempotency_key", nullable=false, length=160) String idempotencyKey;
    @Column(name="trade_plan_id") UUID tradePlanId;
    @Column(name="trade_plan_version") Long tradePlanVersion;
    @Column(name="account_id", nullable=false) UUID accountId;
    @Column(name="requested_at", nullable=false) Instant requestedAt;
    @Column(nullable=false, length=32) String status; @Column(length=32) String decision;
    @Column(name="evaluation_mode", nullable=false, length=32) String evaluationMode;
    @Column(name="context_snapshot_version") Long contextSnapshotVersion;
    @Column(name="daily_reference_balance", precision=30, scale=12) java.math.BigDecimal dailyReferenceBalance;
    @Column(name="daily_loss_limit", precision=30, scale=12) java.math.BigDecimal dailyLossLimit;
    @Column(name="daily_loss_used", precision=30, scale=12) java.math.BigDecimal dailyLossUsed;
    @Column(name="daily_loss_remaining", precision=30, scale=12) java.math.BigDecimal dailyLossRemaining;
    @Column(name="total_drawdown_limit", precision=30, scale=12) java.math.BigDecimal totalDrawdownLimit;
    @Column(name="total_drawdown_used", precision=30, scale=12) java.math.BigDecimal totalDrawdownUsed;
    @Column(name="total_drawdown_remaining", precision=30, scale=12) java.math.BigDecimal totalDrawdownRemaining;
    @Column(name="result_schema_version", nullable=false) int resultSchemaVersion;
    @Column(name="result_payload", nullable=false, columnDefinition="text") String resultPayload;
    @Column(name="response_schema_version", nullable=false) int responseSchemaVersion;
    @Column(name="response_payload", nullable=false, columnDefinition="text") String responsePayload;
}

@Entity(name = "RiskAcknowledgmentOutboxEntity") @Table(name = "risk_acknowledgment_outbox")
class RiskAcknowledgmentOutboxEntity {
    @Id @Column(name="evaluation_id") UUID evaluationId;
    @Column(name="trade_plan_id", nullable=false) UUID tradePlanId;
    @Column(name="trade_plan_version", nullable=false) long tradePlanVersion;
    @Column(nullable=false, length=32) String decision;
    @Column(name="evaluated_at", nullable=false) Instant evaluatedAt;
    @Column(nullable=false, length=16) String status;
    @Column(name="attempt_count", nullable=false) int attemptCount;
    @Column(name="next_attempt_at") Instant nextAttemptAt;
    @Column(name="claim_token") UUID claimToken;
    @Column(name="lease_until") Instant leaseUntil;
    @Column(name="last_error", length=500) String lastError;
    @Column(name="created_at", nullable=false) Instant createdAt;
    @Column(name="updated_at", nullable=false) Instant updatedAt;
    @Column(name="delivered_at") Instant deliveredAt;
}

/** One row per challenge, replaced at each check. */
@Entity(name = "ChallengeMonitoringStateEntity") @Table(name = "challenge_monitoring_state")
class ChallengeMonitoringStateEntity {
    @Id @Column(name="challenge_id") UUID challengeId;
    @Column(name="evaluation_id", nullable=false) UUID evaluationId;
    @Column(name="evaluated_at", nullable=false) Instant evaluatedAt;
    @Column(nullable=false, length=32) String status;
    @Column(length=32) String decision;
    @Column(name="daily_reference_balance", precision=30, scale=12) BigDecimal dailyReferenceBalance;
    @Column(name="daily_loss_limit", precision=30, scale=12) BigDecimal dailyLossLimit;
    @Column(name="daily_loss_used", precision=30, scale=12) BigDecimal dailyLossUsed;
    @Column(name="daily_loss_remaining", precision=30, scale=12) BigDecimal dailyLossRemaining;
    @Column(name="total_drawdown_limit", precision=30, scale=12) BigDecimal totalDrawdownLimit;
    @Column(name="total_drawdown_used", precision=30, scale=12) BigDecimal totalDrawdownUsed;
    @Column(name="total_drawdown_remaining", precision=30, scale=12) BigDecimal totalDrawdownRemaining;
    @Column(name="estimated_equity", precision=30, scale=12) BigDecimal estimatedEquity;
    @Column(name="result_payload", nullable=false, columnDefinition="text") String resultPayload;
    @Column(name="recorded_signature", nullable=false, columnDefinition="text") String recordedSignature;
    @Column(name="recorded_at", nullable=false) Instant recordedAt;
}
