package com.hope.trading.market_data.service;

import com.hope.trading.market_data.config.OrderBookRetentionProperties;
import com.hope.trading.market_data.exception.OrderBookReplayUnavailableException;
import com.hope.trading.market_data.model.OrderBookDependencyState;
import com.hope.trading.market_data.model.OrderBookEvidenceDependency;
import com.hope.trading.market_data.model.OrderBookReplayArtifact;
import com.hope.trading.market_data.model.OrderBookReplayResult;
import com.hope.trading.market_data.model.OrderBookEvidenceSegmentAssessment;
import com.hope.trading.market_data.model.OrderBookEvidenceSegment;
import com.hope.trading.market_data.model.OrderBookRetentionHold;
import com.hope.trading.market_data.model.OrderBookRetirementCandidate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.Map;
import java.util.LinkedHashMap;

@Service
public class OrderBookRetentionService {
    private static final String ARTIFACT_SCHEMA_VERSION = "order-book-replay-artifact-v3";
    private final OrderBookRetentionRepository repository;
    private final OrderBookEvidenceRepository evidenceRepository;
    private final OrderBookReplayService replayService;
    private final OrderBookRetentionProperties properties;
    private final Clock clock;
    private final OrderBookSourceRetirementRepository sourceRetirementRepository;

    public OrderBookRetentionService(OrderBookRetentionRepository repository,
                                     OrderBookEvidenceRepository evidenceRepository,
                                     OrderBookReplayService replayService,
                                     OrderBookRetentionProperties properties, Clock clock) {
        this(repository, evidenceRepository, replayService, properties, clock, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public OrderBookRetentionService(OrderBookRetentionRepository repository,
                                     OrderBookEvidenceRepository evidenceRepository,
                                     OrderBookReplayService replayService,
                                     OrderBookRetentionProperties properties, Clock clock,
                                     OrderBookSourceRetirementRepository sourceRetirementRepository) {
        this.repository = repository;
        this.evidenceRepository = evidenceRepository;
        this.replayService = replayService;
        this.properties = properties;
        this.clock = clock;
        this.sourceRetirementRepository = sourceRetirementRepository;
    }

    @Transactional
    public OrderBookReplayArtifact promoteCanonical(UUID marketId, int depth, Instant cutoff,
                                                    String semanticIdentity, String promotionReason) {
        return promote(replayService.replay(marketId, depth, cutoff), semanticIdentity, promotionReason);
    }

    @Transactional
    public OrderBookReplayArtifact promote(OrderBookReplayResult replay, String semanticIdentity,
                                           String promotionReason) {
        if (replay == null) {
            throw new IllegalArgumentException("only an available replay can be promoted");
        }
        if (replay.status() != OrderBookReplayResult.ReplayStatus.AVAILABLE) {
            throw new OrderBookReplayUnavailableException(
                    "only an available replay can be promoted; status=" + replay.status());
        }
        if (sourceRetirementRepository != null
                && sourceRetirementRepository.isSourceRetired(replay.provider(), replay.providerSymbol(),
                replay.marketId(), replay.depth())) {
            throw new IllegalStateException("cannot promote a replay from a retired source");
        }
        if (semanticIdentity == null || semanticIdentity.isBlank()
                || promotionReason == null || promotionReason.isBlank()) {
            throw new IllegalArgumentException("semantic identity and promotion reason are required");
        }
        if (replay.marketId() == null || replay.sequenceId() == null || replay.evaluationCutoff() == null
                || replay.latestOccurredAt() == null || replay.latestKnownAt() == null
                || replay.sourceStartOrdinal() == null || replay.sourceEndOrdinal() == null
                || replay.sourceEvidenceFingerprint() == null || replay.sourceEvidenceFingerprint().isBlank()
                || replay.sourceTrustStatus() == null || replay.sourceTrustStatus().isBlank()) {
            throw new IllegalArgumentException("replay provenance is required");
        }
        if (!"TRUSTED".equals(replay.sourceTrustStatus())
                || replay.latestOccurredAt().isAfter(replay.evaluationCutoff())
                || replay.latestKnownAt().isAfter(replay.evaluationCutoff())
                || replay.latestOccurredAt().isAfter(replay.latestKnownAt())
                || replay.sourceStartOrdinal() < 0
                || replay.sourceEndOrdinal() < replay.sourceStartOrdinal()
                || replay.sourceEvidenceFingerprints() == null || replay.sourceEvidenceFingerprints().isEmpty()
                || replay.sourceEvidenceFingerprints().stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("replay provenance is inconsistent or uses look-ahead data");
        }
        if (!repository.matchesPersistedEvidence(replay)) {
            throw new IllegalArgumentException("replay provenance does not match persisted evidence");
        }
        if (!evidenceRepository.isCurrentEligibleSequence(
                replay.sequenceId(), replay.marketId(), replay.depth(), replay.evaluationCutoff())) {
            throw new IllegalArgumentException("replay sequence is no longer eligible for promotion");
        }
        Instant createdAt = clock.instant();
        String fingerprint = OrderBookReplayArtifactFingerprint.calculate(replay, semanticIdentity, promotionReason,
                properties.requireArtifactSigningKey());
        OrderBookReplayArtifact artifact = new OrderBookReplayArtifact(
                UUID.randomUUID(), semanticIdentity, fingerprint, replay.marketId(), replay.depth(),
                replay.sequenceId(), replay.evaluationCutoff(), replay.latestOccurredAt(), replay.latestKnownAt(),
                replay.sourceStartOrdinal(), replay.sourceEndOrdinal(), replay.provider(), replay.providerSymbol(),
                replay.normalizationVersion(), ARTIFACT_SCHEMA_VERSION, replay.sourceEvidenceFingerprint(),
                replay.sourceTrustStatus(), replay.sourceEvidenceFingerprints(), replay.bids(), replay.asks(),
                promotionReason, createdAt, replay.sourceEvidenceOrigin());
        OrderBookReplayArtifact promoted;
        if (repository.saveArtifact(artifact)) {
            promoted = artifact;
        } else {
            OrderBookReplayArtifact existing = repository.findArtifactForPromotion(semanticIdentity)
                    .orElseThrow(() -> new IllegalStateException("promotion identity exists without an artifact"));
            if (repository.isInvalidatedSequence(existing.sequenceId())) {
                throw new IllegalStateException(
                        "promotion identity is bound to an invalidated artifact; use a new semantic identity for rebuild");
            }
            if (!existing.artifactFingerprint().equals(artifact.artifactFingerprint())) {
                throw new IllegalStateException("promotion identity conflicts with an existing artifact");
            }
            promoted = existing;
        }
        protectDependency("artifact:" + semanticIdentity, "REPLAY_ARTIFACT", semanticIdentity,
                promoted.artifactId(), promoted.sequenceId(), "promoted replay artifact source protection");
        return promoted;
    }

    @Transactional(readOnly = true)
    public boolean isReusableArtifact(String semanticIdentity) {
        if (semanticIdentity == null || semanticIdentity.isBlank()) {
            return false;
        }
        return repository.findArtifact(semanticIdentity)
                .filter(artifact -> sourceRetirementRepository == null
                        || !sourceRetirementRepository.isSourceRetired(artifact.provider(), artifact.providerSymbol(),
                        artifact.marketId(), artifact.depth()))
                .filter(repository::matchesArtifactFingerprint)
                .isPresent();
    }

    @Transactional
    public OrderBookEvidenceDependency protectDependency(String dependencyKey, String consumerType,
                                                          String consumerIdentity, UUID artifactId,
                                                          UUID sequenceId, String reason) {
        return protectDependency(dependencyKey, consumerType, consumerIdentity, artifactId, sequenceId, null, reason);
    }

    public OrderBookEvidenceDependency protectDependency(String dependencyKey, String consumerType,
                                                          String consumerIdentity, UUID artifactId,
                                                          UUID sequenceId, UUID segmentId, String reason) {
        OrderBookEvidenceDependency dependency = new OrderBookEvidenceDependency(
                UUID.randomUUID(), dependencyKey, consumerType, consumerIdentity, artifactId, sequenceId,
                segmentId, OrderBookDependencyState.PROTECTED, reason, clock.instant(), null);
        if (repository.saveDependency(dependency)) {
            return dependency;
        }
        OrderBookEvidenceDependency existing = repository.findDependency(dependencyKey)
                .orElseThrow(() -> new IllegalStateException("dependency identity exists without a dependency"));
        if (!sameTarget(existing, dependency)) {
            throw new IllegalStateException("dependency key conflicts with an existing target");
        }
        if (existing.state() != OrderBookDependencyState.PROTECTED) {
            throw new IllegalStateException("dependency was explicitly released; use a new promotion identity");
        }
        if (!java.util.Objects.equals(existing.consumerType(), dependency.consumerType())
                || !java.util.Objects.equals(existing.consumerIdentity(), dependency.consumerIdentity())
                || !java.util.Objects.equals(existing.reason(), dependency.reason())) {
            throw new IllegalStateException("dependency key conflicts with existing semantic identity");
        }
        return existing;
    }

    @Transactional
    public boolean releaseDependency(String dependencyKey, String reason) {
        if (repository.releaseDependency(dependencyKey, reason, clock.instant())) {
            return true;
        }
        return repository.findDependency(dependencyKey)
                .map(dependency -> dependency.state() == OrderBookDependencyState.RELEASED)
                .orElse(false);
    }

    @Transactional
    public OrderBookRetentionHold addHold(String holdKey, UUID artifactId, UUID sequenceId, String reason) {
        return addHold(holdKey, artifactId, sequenceId, null, reason);
    }

    public OrderBookRetentionHold addHold(String holdKey, UUID artifactId, UUID sequenceId,
                                          UUID segmentId, String reason) {
        OrderBookRetentionHold hold = new OrderBookRetentionHold(
                UUID.randomUUID(), holdKey, artifactId, sequenceId, segmentId, reason, clock.instant(), null);
        if (repository.saveHold(hold)) {
            return hold;
        }
        OrderBookRetentionHold existing = repository.findHold(holdKey)
                .orElseThrow(() -> new IllegalStateException("hold identity exists without a hold"));
        if (!sameTarget(existing, hold)) {
            throw new IllegalStateException("hold key conflicts with an existing target");
        }
        if (!java.util.Objects.equals(existing.reason(), hold.reason())) {
            throw new IllegalStateException("hold key conflicts with existing semantic identity");
        }
        return existing;
    }

    @Transactional
    public boolean releaseHold(String holdKey) {
        if (repository.releaseHold(holdKey, clock.instant())) {
            return true;
        }
        return repository.findHold(holdKey)
                .map(hold -> !hold.active())
                .orElse(false);
    }

    @Transactional
    public RetirementPreview previewRetirement() {
        Instant selectedAt = clock.instant();
        List<OrderBookRetirementCandidate> candidates = repository.findRetirementCandidates(
                selectedAt.minus(properties.getInvalidatedDiagnosticRetention()));
        List<OrderBookEvidenceSegmentAssessment> segments = repository.assessSegments(1000);
        boolean segmentsTruncated = repository.countRetainableSegments() > segments.size();
        Map<String, Long> blockers = new LinkedHashMap<>();
        segments.stream().flatMap(value -> value.blockers().stream())
                .map(Enum::name)
                .forEach(blocker -> blockers.merge(blocker, 1L, Long::sum));
        String segmentDetails = segments.stream()
                .map(this::segmentDetails)
                .reduce((left, right) -> left + "," + right)
                .orElse("none");
        String details = candidates.stream().map(repository::retirementDetails)
                .reduce((left, right) -> left + "," + right)
                .orElse("none") + ";segments=" + segmentDetails
                + ";segmentsTruncated=" + segmentsTruncated;
        String operationFingerprint = fingerprint(details);
        repository.recordDryRun(operationFingerprint, details, selectedAt, UUID.randomUUID());
        return new RetirementPreview(operationFingerprint, selectedAt, candidates, segments, blockers, segmentsTruncated);
    }

    @Transactional
    public int retire(String dryRunFingerprint, OrderBookRetirementCandidate candidate) {
        if (!properties.isDestructiveRetirementEnabled()) {
            throw new IllegalStateException("destructive Order Book retirement is disabled");
        }
        if (candidate == null) {
            throw new IllegalArgumentException("retirement candidate is required");
        }
        if (dryRunFingerprint == null || dryRunFingerprint.isBlank()) {
            throw new IllegalArgumentException("dry-run fingerprint is required");
        }
        String details = repository.retirementDetails(candidate);
        String operationFingerprint = fingerprint(dryRunFingerprint + "|" + details);
        if (!repository.matchesDryRun(dryRunFingerprint, details)) {
            throw new IllegalStateException("retirement candidate is not confirmed by a recorded dry-run");
        }
        repository.recordMutation(operationFingerprint, details, clock.instant(), UUID.randomUUID());
        int retired = repository.retireEvidence(candidate, properties.getRetirementBatchSize(),
                clock.instant().minus(properties.getInvalidatedDiagnosticRetention()));
        if (retired < properties.getRetirementBatchSize()) {
            repository.completeOperation(operationFingerprint, clock.instant(), retired);
        } else {
            repository.recordPartialOperation(operationFingerprint, retired);
        }
        return retired;
    }

    @Transactional
    public int retire(String dryRunFingerprint, OrderBookEvidenceSegmentAssessment assessment) {
        if (!properties.isDestructiveRetirementEnabled()) {
            throw new IllegalStateException("destructive Order Book retirement is disabled");
        }
        if (dryRunFingerprint == null || dryRunFingerprint.isBlank()) {
            throw new IllegalArgumentException("dry-run fingerprint is required");
        }
        if (assessment == null || !assessment.eligible()) {
            throw new IllegalArgumentException("an eligible segment assessment is required");
        }
        String details = segmentDetails(assessment);
        if (!repository.matchesDryRun(dryRunFingerprint, details)) {
            throw new IllegalStateException("retirement segment is not confirmed by a recorded dry-run");
        }
        String operationFingerprint = fingerprint(dryRunFingerprint + "|" + details);
        repository.recordMutation(operationFingerprint, details, clock.instant(), UUID.randomUUID());
        int retired = repository.retireEvidenceSegment(assessment.segment(), properties.getRetirementBatchSize(),
                clock.instant().minus(properties.getInvalidatedDiagnosticRetention()));
        if (retired < properties.getRetirementBatchSize()) {
            repository.completeOperation(operationFingerprint, clock.instant(), retired);
        } else {
            repository.recordPartialOperation(operationFingerprint, retired);
        }
        return retired;
    }

    private String segmentDetails(OrderBookEvidenceSegmentAssessment assessment) {
        return assessment.segment().segmentId() + ":eligible=" + assessment.eligible()
                + ":blockers=" + assessment.blockers();
    }

    private boolean sameTarget(OrderBookEvidenceDependency left, OrderBookEvidenceDependency right) {
        return java.util.Objects.equals(left.artifactId(), right.artifactId())
                && java.util.Objects.equals(left.sequenceId(), right.sequenceId())
                && java.util.Objects.equals(left.segmentId(), right.segmentId());
    }

    private boolean sameTarget(OrderBookRetentionHold left, OrderBookRetentionHold right) {
        return java.util.Objects.equals(left.artifactId(), right.artifactId())
                && java.util.Objects.equals(left.sequenceId(), right.sequenceId())
                && java.util.Objects.equals(left.segmentId(), right.segmentId());
    }

    private String fingerprint(String material, Instant timestamp) {
        return fingerprint(material + "|" + timestamp);
    }

    private String fingerprint(String material) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(64);
            for (byte value : digest) {
                result.append(String.format("%02x", value));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }

    public record RetirementPreview(String operationFingerprint, Instant selectedAt,
                                    List<OrderBookRetirementCandidate> candidates,
                                    List<OrderBookEvidenceSegmentAssessment> segments,
                                    Map<String, Long> blockers,
                                    boolean segmentsTruncated) {
        public RetirementPreview(String operationFingerprint, Instant selectedAt,
                                 List<OrderBookRetirementCandidate> candidates) {
            this(operationFingerprint, selectedAt, candidates, List.of(), Map.of(), false);
        }

        public RetirementPreview(String operationFingerprint, Instant selectedAt,
                                 List<OrderBookRetirementCandidate> candidates,
                                 List<OrderBookEvidenceSegmentAssessment> segments,
                                 Map<String, Long> blockers) {
            this(operationFingerprint, selectedAt, candidates, segments, blockers, false);
        }

        public RetirementPreview {
            candidates = List.copyOf(candidates);
            segments = List.copyOf(segments);
            blockers = Map.copyOf(blockers);
        }
    }
}
