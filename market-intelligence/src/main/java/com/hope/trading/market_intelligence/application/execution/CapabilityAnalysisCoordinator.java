package com.hope.trading.market_intelligence.application.execution;

import com.hope.trading.market_intelligence.application.capability.ProductionArtifactTypes;
import com.hope.trading.market_intelligence.application.capability.DisabledAiAnalysisCapability;
import com.hope.trading.market_intelligence.application.context.IntelligenceContextAssembler;
import com.hope.trading.market_intelligence.application.planning.ExecutionPlanner;
import com.hope.trading.market_intelligence.application.planning.PlanningRequest;
import com.hope.trading.market_intelligence.application.port.ArtifactPersistencePort;
import com.hope.trading.market_intelligence.application.port.MarketThesisRepository;
import com.hope.trading.market_intelligence.application.research.HistoricalReconstructionPolicy;
import com.hope.trading.market_intelligence.application.strategy.AnalysisExecutionPlan;
import com.hope.trading.market_intelligence.application.strategy.AnalysisStrategyRegistry;
import com.hope.trading.market_intelligence.domain.*;
import com.hope.trading.market_intelligence.domain.tradeability.TradeabilityCapabilityContent;
import com.hope.trading.market_intelligence.domain.tradeability.ForexCfdMarket;
import com.hope.trading.market_intelligence.application.capability.TradeabilityAnalysisCapability;
import com.hope.trading.market_intelligence.domain.thesis.MarketThesis;
import com.hope.trading.market_intelligence.domain.artifact.*;
import com.hope.trading.market_intelligence.domain.capability.*;
import com.hope.trading.market_intelligence.domain.planning.ArtifactDescriptor;
import com.hope.trading.market_intelligence.domain.execution.AnalysisResultQuality;
import com.hope.trading.market_intelligence.domain.orderbook.OrderBookLiquidityFeatureSet;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Authoritative production bridge from the public analysis lifecycle to ADR-023. */
@Service
public class CapabilityAnalysisCoordinator {
    private final AnalysisStrategyRegistry strategies;
    private final IntelligenceContextAssembler contexts;
    private final ArtifactPersistencePort artifacts;
    private final ExecutionPlanner planner;
    private final ExecutionEngine engine;
    private final Clock clock;
    private final MarketThesisRepository theses;
    private final Map<UUID, ExecutionControl> controls = new ConcurrentHashMap<>();

    @Autowired
    public CapabilityAnalysisCoordinator(
            AnalysisStrategyRegistry strategies,
            IntelligenceContextAssembler contexts,
            ArtifactPersistencePort artifacts,
            ExecutionPlanner planner,
            ExecutionEngine engine,
            Clock clock,
            MarketThesisRepository theses
    ) {
        this.strategies = strategies;
        this.contexts = contexts;
        this.artifacts = artifacts;
        this.planner = planner;
        this.engine = engine;
        this.clock = clock;
        this.theses = theses;
    }

    public CapabilityAnalysisCoordinator(
            AnalysisStrategyRegistry strategies,
            IntelligenceContextAssembler contexts,
            ArtifactPersistencePort artifacts,
            ExecutionPlanner planner,
            ExecutionEngine engine,
            Clock clock) {
        this(strategies, contexts, artifacts, planner, engine, clock, null);
    }

    public ConsolidatedIntelligence analyze(
            UUID analysisExecutionId, IntelligenceAnalysisRequest request) {
        return analyze(analysisExecutionId, request, null);
    }

    public ConsolidatedIntelligence analyze(
            UUID analysisExecutionId, IntelligenceAnalysisRequest request,
            Set<String> requestedCapabilityIds) {
        request = enrichThesis(request);
        Instant startedAt = clock.instant();
        AnalysisExecutionPlan strategy = strategies.strategy(request.mode()).plan(request);
        List<ContextRequirement> requirements = strategy.baselineContext();
        IntelligenceContext context = contexts.assemble(request, requirements);
        validateRequiredContext(context, requirements);
        request = evaluatedRequest(request, context);
        Set<ArtifactDescriptor> descriptors = materializeInitialArtifacts(
                analysisExecutionId, request, context);
        Set<CapabilityId> selected = HistoricalReconstructionPolicy.OBJECTIVE.equals(request.objective())
                ? HistoricalReconstructionPolicy.ALLOWED_CAPABILITIES.stream()
                .map(CapabilityId::new).collect(java.util.stream.Collectors.toSet())
                : requestedCapabilityIds == null
                ? strategy.capabilityIds().stream()
                .limit(strategy.maximumCapabilities())
                .map(CapabilityId::new)
                .collect(java.util.stream.Collectors.toSet())
                : requestedCapabilityIds.stream().map(CapabilityId::new)
                .collect(java.util.stream.Collectors.toSet());
        if (quoteProfileDoesNotApply(request, context)) {
            selected.remove(new CapabilityId(TradeabilityAnalysisCapability.CAPABILITY_ID));
        }
        if (HistoricalReconstructionPolicy.OBJECTIVE.equals(request.objective())) {
            HistoricalReconstructionPolicy.requireAllowed(
                    selected.stream().map(CapabilityId::value).collect(java.util.stream.Collectors.toSet()));
        }
        ExecutionControl control = new ExecutionControl();
        controls.put(analysisExecutionId, control);
        try {
            ExecutionSummary summary = engine.execute(
                    planner.plan(new PlanningRequest(
                            analysisExecutionId, selected, Set.of(), descriptors,
                             context.fingerprint().value(), request.evaluationCutoff(),
                              executionParameters(request, context, strategy))), control);
            return consolidate(request, context, summary, startedAt, strategy.timeout());
        } finally {
            controls.remove(analysisExecutionId);
        }
    }

    private static IntelligenceAnalysisRequest evaluatedRequest(
            IntelligenceAnalysisRequest request, IntelligenceContext context) {
        return request.liveScan()
                ? context.evaluationCutoff().map(request::withEvaluationCutoff).orElse(request)
                : request;
    }

    /** The quote profile is requested for a whole scan and applied market by market (ADR-100). */
    private static boolean quoteProfileDoesNotApply(
            IntelligenceAnalysisRequest request, IntelligenceContext context) {
        return request.evidencePolicy() == EvidenceAcquisitionPolicy.LIVE_CURRENT
                && request.tradeabilityEvidenceProfile() == TradeabilityEvidenceProfile.FOREX_QUOTE_BASIC
                && !ForexCfdMarket.matches(
                context.section(ContextSectionType.MARKET_IDENTITY).orElse(null));
    }

    private Map<String, Object> executionParameters(
            IntelligenceAnalysisRequest request, IntelligenceContext context,
            AnalysisExecutionPlan strategy) {
        Map<String, Object> parameters = new HashMap<>();
        if (request.thesis() != null) parameters.put("marketThesis", request.thesis());
        parameters.put("authorizedContext", context);
        parameters.put("capabilityTimeout", strategy.timeout());
        parameters.put("evidencePolicy", request.evidencePolicy());
        parameters.put("tradeabilityEvidenceProfile", request.tradeabilityEvidenceProfile());
        return parameters;
    }

    private IntelligenceAnalysisRequest enrichThesis(IntelligenceAnalysisRequest request) {
        if (request.thesis() != null || theses == null) return request;
        var candidates = theses.findByMarket(request.marketId()).stream()
                .filter(value -> request.evaluationCutoff() == null
                        || !value.sourceCutoff().isAfter(request.evaluationCutoff()))
                .toList();
        var instruments = candidates.stream().map(value -> value.instrument().toLowerCase()).distinct().toList();
        if (instruments.size() != 1) return request;
        return candidates.stream()
                .filter(value -> value.instrument().equalsIgnoreCase(instruments.getFirst()))
                .max(java.util.Comparator.comparing(MarketThesis::version))
                .map(request::withThesis)
                .orElse(request);
    }

    private void validateRequiredContext(
            IntelligenceContext context,
            List<ContextRequirement> requirements
    ) {
        requirements.stream()
                .filter(ContextRequirement::required)
                .forEach(requirement -> {
                    ContextSection section = context.section(requirement.sectionType())
                            .orElse(ContextSection.missing(requirement,
                                    "Required context is missing"));
                    if (section.status().blocksAnalysis()) {
                        throw new AnalysisContextUnavailableException(
                                failureCode(requirement.sectionType(), false),
                                section.message() == null
                                        ? "Required context is unavailable"
                                        : section.message()
                        );
                    }
                    if (requirement.sectionType() == ContextSectionType.MARKET_SNAPSHOT
                            && section.status() == ContextSectionStatus.STALE) {
                        throw new AnalysisContextUnavailableException(
                                failureCode(requirement.sectionType(), true),
                                section.message() == null
                                        ? "Current market snapshot is stale"
                                        : section.message()
                        );
                    }
                });
    }

    public void cancel(UUID analysisExecutionId) {
        ExecutionControl control = controls.get(analysisExecutionId);
        if (control != null) {
            control.requestCancellation(new CancellationRequest(
                    clock.instant(), "analysis-execution", "Public analysis cancelled",
                    CancellationSource.USER, analysisExecutionId.toString()));
        }
    }

    private Set<ArtifactDescriptor> materializeInitialArtifacts(
            UUID executionId, IntelligenceAnalysisRequest request, IntelligenceContext context) {
        Set<ArtifactDescriptor> result = new HashSet<>();
        context.sections().values().stream()
                .filter(section -> section.status() == ContextSectionStatus.AVAILABLE
                        || section.status() == ContextSectionStatus.STALE)
                .filter(section -> section.payload() != null)
                .forEach(section -> {
                    ArtifactType type = switch (section.type()) {
                        case MARKET_IDENTITY -> ProductionArtifactTypes.MARKET_IDENTITY;
                        case MARKET_SNAPSHOT -> ProductionArtifactTypes.MARKET_SNAPSHOT;
                        case ORDER_BOOK -> ProductionArtifactTypes.ORDER_BOOK_REPLAY;
                        case HISTORICAL_OHLC -> ProductionArtifactTypes.OHLC_HISTORY;
                        case TREND_CONTEXT -> ProductionArtifactTypes.TREND_CONTEXT_HISTORY;
                        case NEWS -> ProductionArtifactTypes.NEWS_CONTEXT;
                        default -> null;
                    };
                    if (type == null) return;
                     Instant occurredAt = producedAt(section);
                    Instant producedAt = occurredAt == null
                            ? section.provenance().fetchedAt() : occurredAt;
                    String sourceVersion = sourceVersion(section);
                    ArtifactScope scope = ArtifactScope.publicMarket(
                            request.marketId(), timeframe(section), request.mode());
                    ArtifactFingerprint inputFingerprint = ArtifactFingerprint.ofInputs(
                            List.of(request.marketId() + ":" + sourceVersion + ":" + section.payload()));
                    StoredArtifact stored = new StoredArtifact(
                            new ArtifactCacheKey(
                                    new ArtifactIdentity(type.value(), "market-data", sourceVersion),
                                    scope, ArtifactFingerprint.empty(), inputFingerprint),
                            section.payload(),
                            ArtifactFreshness.validUntil(
                                    producedAt, validUntil(request, section, producedAt), sourceVersion),
                            new ArtifactProvenance(
                                     "market-data", sourceVersion, null, producedAt, Set.of(), Set.of())
                                               .withContextFingerprint(context.fingerprint().value())
                                               .withEvidenceFingerprint(section.provenance().evidenceFingerprint())
                                               .withEvidenceContext(section.provenance().evidencePolicy(),
                                                       section.provenance().observationCount(),
                                                       section.provenance().evaluationCutoff()),
                            section.status() == ContextSectionStatus.STALE
                                    ? AnalysisResultQuality.DEGRADED
                                     : AnalysisResultQuality.COMPLETE,
                             ProductionArtifactTypes.V1);
                    artifacts.save(executionId, new ProducedArtifact(
                            type, ProductionArtifactTypes.V1, stored));
                    result.add(new ArtifactDescriptor(type, ProductionArtifactTypes.V1));
                });
        return Set.copyOf(result);
    }

    private ConsolidatedIntelligence consolidate(
            IntelligenceAnalysisRequest request, IntelligenceContext context,
            ExecutionSummary summary, Instant startedAt, Duration timeout) {
        Instant completedAt = clock.instant();
        List<com.hope.trading.market_intelligence.domain.capability.CapabilityExecution> terminal =
                summary.attempts().stream().filter(item -> item.state().isTerminal()).toList();
        List<IntelligenceFinding> findings = terminal.stream()
                .filter(item -> item.state() == CapabilityExecutionState.COMPLETED)
                .flatMap(item -> item.result().stream())
                .flatMap(result -> result.findings().stream())
                .collect(java.util.stream.Collectors.toCollection(ArrayList::new));
        findings.addAll(terminal.stream()
                .filter(item -> item.state() == CapabilityExecutionState.COMPLETED)
                .flatMap(item -> item.result().stream())
                .filter(item -> item.completeness() == CapabilityCompleteness.COMPLETE)
                .filter(item -> !item.metrics().isEmpty())
                .filter(this::hasDeterministicMeasurementsArtifact)
                .map(result -> finding(request, result, completedAt))
                .toList());
        List<String> warnings = new ArrayList<>();
        context.sections().values().stream()
                .filter(item -> item.status() != ContextSectionStatus.AVAILABLE)
                .map(ContextSection::message).filter(Objects::nonNull).forEach(warnings::add);
        terminal.stream().filter(item -> item.state() != CapabilityExecutionState.COMPLETED)
                .map(item -> item.capabilityId().value() + " ended " + item.state())
                .forEach(warnings::add);
        IntelligenceExecutionStatus status;
        if (terminal.isEmpty() || terminal.stream().allMatch(
                item -> item.state() != CapabilityExecutionState.COMPLETED)) {
            status = IntelligenceExecutionStatus.FAILED;
        } else if (terminal.stream().anyMatch(
                item -> item.state() != CapabilityExecutionState.COMPLETED)) {
            status = IntelligenceExecutionStatus.PARTIAL;
        } else if (!warnings.isEmpty()) {
            status = IntelligenceExecutionStatus.DEGRADED;
        } else {
            status = IntelligenceExecutionStatus.COMPLETE;
        }
        List<ContextSectionSummary> sections = context.sections().values().stream()
                .map(this::summary).toList();
        List<com.hope.trading.market_intelligence.domain.CapabilityExecution> executions = terminal.stream()
                .map(item -> new com.hope.trading.market_intelligence.domain.CapabilityExecution(
                        item.capabilityId().value(), item.capabilityId().value()
                                .equals(DisabledAiAnalysisCapability.CAPABILITY_ID)
                                ? AnalysisOrigin.AI : AnalysisOrigin.DETERMINISTIC,
                        legacyState(item.state()), duration(item),
                        item.failure().map(value -> value.errorCode()).orElse(null)))
                .toList();
        return new ConsolidatedIntelligence(
                request.analysisId(), request.marketId(), request.mode(), status,
                sections, findings, warnings,
                new AnalysisExecutionMetadata(
                        request.analysisId(), request.mode(), startedAt, completedAt,
                        Duration.between(startedAt, completedAt), timeout, executions,
                        context.fingerprint().value()), context);
    }

    private IntelligenceFinding finding(
            IntelligenceAnalysisRequest request, CapabilityResult result, Instant generatedAt) {
        ArtifactContent content = result.artifacts().stream()
                .map(ProducedArtifact::artifact).map(StoredArtifact::content)
                .findFirst().orElseThrow();
        String capabilityId = result.artifacts().getFirst().artifact().provenance().producerId();
        if (content instanceof OrderBookLiquidityFeatureSet details) {
            return new IntelligenceFinding(
                    capabilityId + ":" + request.marketId() + ":" + details.evaluationCutoff(),
                    capabilityId, AnalysisOrigin.DETERMINISTIC,
                    FindingType.DETERMINISTIC_FINDING, "Order Book liquidity",
                    "Deterministic liquidity measurements from a strict Order Book replay.",
                    result.metrics(), BigDecimal.ONE, Set.of(ContextSectionType.ORDER_BOOK), generatedAt);
        }
        if (content instanceof TradeabilityCapabilityContent details) {
            return new IntelligenceFinding(
                    capabilityId + ":" + request.marketId() + ":" + details.assessment().cutoff(),
                    capabilityId, AnalysisOrigin.DETERMINISTIC,
                    FindingType.DETERMINISTIC_FINDING, "Market tradeability evidence",
                    "Structured execution-context evidence without an implicit suitability score.",
                    result.metrics(), BigDecimal.ONE,
                    Set.of(ContextSectionType.MARKET_SNAPSHOT, ContextSectionType.ORDER_BOOK,
                            ContextSectionType.HISTORICAL_OHLC, ContextSectionType.NEWS), generatedAt);
        }
        DeterministicMeasurements details = (DeterministicMeasurements) content;
        return new IntelligenceFinding(
                capabilityId + ":" + request.marketId() + ":" + details.observedAt(),
                capabilityId, AnalysisOrigin.DETERMINISTIC,
                FindingType.DETERMINISTIC_FINDING, details.title(), details.explanation(),
                result.metrics(), BigDecimal.ONE, Set.of(), generatedAt);
    }

    private boolean hasDeterministicMeasurementsArtifact(CapabilityResult result) {
        return result.artifacts().stream()
                .map(ProducedArtifact::artifact)
                .map(StoredArtifact::content)
                .anyMatch(value -> value instanceof DeterministicMeasurements
                        || value instanceof OrderBookLiquidityFeatureSet
                        || value instanceof TradeabilityCapabilityContent);
    }

    private ContextSectionSummary summary(ContextSection section) {
        ContextProvenance provenance = section.provenance();
        return new ContextSectionSummary(
                section.type(), section.status(), section.sensitivity(),
                provenance == null ? null : provenance.source(),
                provenance == null ? null : provenance.sourceOccurredAt(),
                provenance == null ? null : provenance.fetchedAt(),
                provenance == null ? null : provenance.sourceReference(),
                provenance == null ? null : provenance.sourceVersion(),
                provenance == null ? null : provenance.normalizationVersion(),
                provenance == null ? null : provenance.evidencePolicy(),
                provenance == null ? null : provenance.evidenceFingerprint(),
                provenance == null ? null : provenance.observationCount(),
                provenance == null ? null : provenance.evaluationCutoff(),
                provenance == null ? null : provenance.capturedAt(),
                provenance == null ? null : provenance.knownAt(),
                section.message());
    }

    private String sourceVersion(ContextSection section) {
        ContextProvenance provenance = section.provenance();
        Instant sourceAt = provenance.sourceOccurredAt() == null
                ? provenance.fetchedAt() : provenance.sourceOccurredAt();
        return String.join(":",
                String.valueOf(provenance.source()),
                String.valueOf(sourceAt),
                String.valueOf(provenance.evidencePolicy()),
                String.valueOf(provenance.evidenceFingerprint()),
                String.valueOf(provenance.normalizationVersion()));
    }

    /**
     * In a live scan, the age of the calendar and of the completed candles is judged where they
     * are read. That status is kept instead of being replaced by the age of the last event, or
     * of the opening of the last candle.
     */
    private Instant validUntil(
            IntelligenceAnalysisRequest request, ContextSection section, Instant producedAt) {
        Instant standard = producedAt.plus(Duration.ofMinutes(15));
        Instant cutoff = section.provenance().evaluationCutoff();
        boolean judgedAtSource = section.type() == ContextSectionType.NEWS
                || section.type() == ContextSectionType.HISTORICAL_OHLC;
        if (!request.liveScan() || !judgedAtSource || cutoff == null) {
            return standard;
        }
        if (section.status() == ContextSectionStatus.STALE) return producedAt;
        return cutoff.isAfter(standard) ? cutoff : standard;
    }

    private Instant producedAt(ContextSection section) {
        if (section.payload() instanceof NewsContext news) {
            return java.util.stream.Stream.concat(
                            news.events().stream().flatMap(value -> java.util.stream.Stream.of(
                                    value.sourceUpdatedAt(), value.fetchedAt())),
                            news.news().stream().flatMap(value -> java.util.stream.Stream.of(
                                    value.sourceUpdatedAt(), value.fetchedAt())))
                    .filter(Objects::nonNull)
                    .max(Comparator.naturalOrder())
                    .orElseGet(() -> fallbackProducedAt(section));
        }
        return fallbackProducedAt(section);
    }

    private Instant fallbackProducedAt(ContextSection section) {
        Instant sourceOccurredAt = section.provenance().sourceOccurredAt();
        return sourceOccurredAt == null ? section.provenance().fetchedAt() : sourceOccurredAt;
    }

    private String timeframe(ContextSection section) {
        if (section.type() == ContextSectionType.ORDER_BOOK) return "ORDER_BOOK";
        return section.payload() instanceof HistoricalOhlcContext ohlc ? ohlc.interval() : null;
    }


    private CapabilityExecutionStatus legacyState(CapabilityExecutionState state) {
        return switch (state) {
            case COMPLETED -> CapabilityExecutionStatus.COMPLETED;
            case SKIPPED -> CapabilityExecutionStatus.SKIPPED;
            case TIMED_OUT -> CapabilityExecutionStatus.TIMED_OUT;
            case FAILED, CANCELLED -> CapabilityExecutionStatus.FAILED;
            default -> throw new IllegalArgumentException("Execution is not terminal");
        };
    }

    private Duration duration(
            com.hope.trading.market_intelligence.domain.capability.CapabilityExecution execution) {
        return execution.startedAt().map(start -> Duration.between(
                start, execution.completedAt().orElse(start))).orElse(Duration.ZERO);
    }

    private String failureCode(ContextSectionType type, boolean stale) {
        if (type == ContextSectionType.MARKET_SNAPSHOT) {
            return stale ? "MARKET_SNAPSHOT_STALE" : "MARKET_SNAPSHOT_UNAVAILABLE";
        }
        return stale ? "CONTEXT_STALE" : "CONTEXT_UNAVAILABLE";
    }
}
