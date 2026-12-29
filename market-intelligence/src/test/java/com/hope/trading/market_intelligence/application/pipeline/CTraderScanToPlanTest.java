package com.hope.trading.market_intelligence.application.pipeline;

import com.hope.trading.market_intelligence.adapter.marketdata.*;
import com.hope.trading.market_intelligence.adapter.news.NewsClient;
import com.hope.trading.market_intelligence.adapter.news.NewsContextContextContributor;
import com.hope.trading.market_intelligence.adapter.persistence.*;
import com.hope.trading.market_intelligence.application.capability.*;
import com.hope.trading.market_intelligence.application.context.IntelligenceContextAssembler;
import com.hope.trading.market_intelligence.application.execution.*;
import com.hope.trading.market_intelligence.application.observation.ObservationBuilder;
import com.hope.trading.market_intelligence.application.opportunity.*;
import com.hope.trading.market_intelligence.application.planning.*;
import com.hope.trading.market_intelligence.application.port.MarketThesisRepository;
import com.hope.trading.market_intelligence.application.strategy.ActiveAnalysisStrategy;
import com.hope.trading.market_intelligence.application.strategy.AnalysisStrategyRegistry;
import com.hope.trading.market_intelligence.application.thesis.MarketThesisComposer;
import com.hope.trading.market_intelligence.application.tradeplan.TradePlanTestFixtures;
import com.hope.trading.market_intelligence.domain.*;
import com.hope.trading.market_intelligence.domain.execution.*;
import com.hope.trading.market_intelligence.domain.observation.ObservationFactory;
import com.hope.trading.market_intelligence.domain.opportunity.*;
import com.hope.trading.market_intelligence.domain.thesis.*;
import com.hope.trading.market_intelligence.domain.trendcontext.*;
import com.hope.trading.market_intelligence.strategy.application.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Story 0270: a live scan of a cTrader Forex market goes from its evidence to a plan.
 * Only Market Data, News Service and the databases are replaced.
 */
class CTraderScanToPlanTest {
    private static final Instant NOW = TradePlanTestFixtures.NOW;
    private static final Instant SCAN_REQUESTED_AT = NOW.minusSeconds(2);
    private static final Instant CALENDAR_READ_AT = NOW.minus(Duration.ofMinutes(20));
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final UUID marketId = UUID.randomUUID();
    private final UUID executionId = UUID.randomUUID();
    private final MarketDataClient marketData = mock(MarketDataClient.class);
    private final NewsClient news = mock(NewsClient.class);
    private final Map<UUID, MarketThesis> theses = new LinkedHashMap<>();
    private final InMemoryAnalysisExecutionRepository executions = new InMemoryAnalysisExecutionRepository();
    private final TradePlanTestFixtures.Environment environment = TradePlanTestFixtures.environment();
    private final LocalCapabilityExecutor capabilityExecutor = new LocalCapabilityExecutor(2);
    private final ExecutorService dispatchExecutor = Executors.newSingleThreadExecutor();

    @BeforeEach
    void favourableMarket() {
        market("EUR/USD", "EUR", "USD", "CFD");
        quoteAt(NOW.minusSeconds(1), "FRESH");
        when(marketData.findOhlc(eq(marketId), anyString(), anyInt()))
                .thenAnswer(call -> risingCandles(call.getArgument(1), call.getArgument(2)));
        calendar("AVAILABLE", List.of());
    }

    @AfterEach
    void stop() {
        dispatchExecutor.shutdownNow();
        capabilityExecutor.close();
    }

    @Test
    void favourableEvidenceBecomesAPlan() {
        MarketThesis thesis = scan();

        assertThat(thesis.state()).as("%s %s", thesis.reasons(), blocking(thesis))
                .isEqualTo(MarketThesisState.CANDIDATE);
        assertThat(codes(thesis)).contains("NEWS_CALENDAR_COVERAGE_PARTIAL");

        var plan = prepare();
        assertThat(environment.plans().findLatestForOpportunity(opportunity().id()))
                .singleElement().satisfies(value -> assertThat(value.id().value()).isEqualTo(plan.tradePlanId()));
    }

    @Test
    void theScanIsEvaluatedAfterItsEvidenceWasCollectedAndKeepsOneCutoff() {
        MarketThesis thesis = scan();

        AnalysisExecution execution = executions.findById(executionId).orElseThrow();
        assertThat(execution.provenance().evaluationCutoff()).isEqualTo(NOW);
        assertThat(thesis.sourceCutoff()).isEqualTo(NOW);
        assertThat(execution.result().orElseThrow().contextSections())
                .filteredOn(section -> section.fetchedAt() != null)
                .isNotEmpty()
                .allSatisfy(section -> assertThat(section.evaluationCutoff()).isEqualTo(NOW));
    }

    @Test
    void aScanWithoutTheQuoteProfileStaysBlocked() {
        assertBlocked(scan(TradeabilityEvidenceProfile.UNSUPPORTED),
                MarketThesisState.NO_TRADE, "TRADEABILITY_UNAVAILABLE");
    }

    @Test
    void theQuoteProfileHasNoEffectOnAMarketThatIsNotAForexCfd() {
        market("EUR/USD", "EUR", "USD", "SPOT");

        assertBlocked(scan(), MarketThesisState.NO_TRADE, "TRADEABILITY_UNAVAILABLE");
        assertThat(executions.findById(executionId).orElseThrow().result().orElseThrow().warnings())
                .noneMatch(warning -> warning.contains(TradeabilityAnalysisCapability.CAPABILITY_ID));
    }

    @Test
    void anUnavailableCalendarBlocks() {
        calendar("UNAVAILABLE", List.of());
        assertBlocked(scan(), MarketThesisState.NO_TRADE, "NEWS_CONTEXT_UNAVAILABLE");
    }

    @Test
    void anIncompleteCalendarBlocks() {
        calendar("INCOMPLETE", List.of());
        assertBlocked(scan(), MarketThesisState.NO_TRADE, "NEWS_CONTEXT_UNAVAILABLE");
    }

    @Test
    void aCalendarThatIsTooOldBlocks() {
        calendar("STALE", List.of());
        assertBlocked(scan(), MarketThesisState.WATCH, "NEWS_CONTEXT_STALE");
    }

    @Test
    void aStaleCalendarIsNotRefreshedByARecentEvent() {
        calendar("STALE", List.of(event(NOW.plus(Duration.ofHours(5)), "LOW")));
        assertBlocked(scan(), MarketThesisState.WATCH, "NEWS_CONTEXT_STALE");
    }

    @Test
    void aCalendarThatCoversNeitherCurrencyBlocks() {
        calendar("AVAILABLE", List.of(), List.of("EUR", "USD"));
        assertBlocked(scan(), MarketThesisState.NO_TRADE, "NEWS_CALENDAR_NOT_COVERED");
    }

    @Test
    void anImportantEventNearbyBlocks() {
        calendar("AVAILABLE", List.of(event(NOW.plus(Duration.ofMinutes(20)), "HIGH")));
        assertBlocked(scan(), MarketThesisState.NO_TRADE, "BLOCKING_EVENT_RISK");
    }

    @Test
    void anImportantEventJustPublishedBlocksEvenWithoutAPublicationTime() {
        calendar("AVAILABLE", List.of(event(NOW.minus(Duration.ofMinutes(10)), "HIGH")));
        assertBlocked(scan(), MarketThesisState.NO_TRADE, "BLOCKING_EVENT_RISK");
    }

    @Test
    void anImportantEventLaterInTheDayDoesNotBlock() {
        calendar("AVAILABLE", List.of(event(NOW.plus(Duration.ofHours(3)), "HIGH")));
        assertThat(scan().state()).isEqualTo(MarketThesisState.CANDIDATE);
    }

    @Test
    void aQuoteThatIsTooOldIsRefused() {
        quoteAt(NOW.minusSeconds(120), "STALE");
        run(TradeabilityEvidenceProfile.FOREX_QUOTE_BASIC);

        assertThat(theses).isEmpty();
        assertThat(executions.findById(executionId).orElseThrow().failureCode())
                .contains("MARKET_SNAPSHOT_STALE");
    }

    @Test
    void missingCandlesBlock() {
        when(marketData.findOhlc(eq(marketId), eq("ONE_HOUR"), anyInt())).thenReturn(List.of());
        assertThat(scan().state()).isNotEqualTo(MarketThesisState.CANDIDATE);
    }

    private void assertBlocked(MarketThesis thesis, MarketThesisState state, String code) {
        assertThat(thesis.state()).isEqualTo(state);
        assertThat(codes(thesis)).contains(code);
        assertThatThrownBy(this::prepare).isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("MARKET_THESIS_PREPARATION_BLOCKED_" + state);
    }

    private OpportunityTradePlanGenerationService.GenerationResponse prepare() {
        return new OpportunityTradePlanGenerationService(
                environment.opportunities(), thesisRepository(), environment.contexts(), marketData,
                environment.service(), environment.plans(), CLOCK, Duration.ofSeconds(30))
                .generate(opportunity().id().value(), environment.owner(), opportunity().version().value(),
                        environment.context().tradingAccountId(),
                        TradePlanTestFixtures.context(UUID.randomUUID(), 1, environment.owner(),
                                environment.context().tradingAccountId()));
    }

    private TradingOpportunity opportunity() {
        return environment.opportunities().findActive().stream()
                .filter(value -> value.marketId().filter(marketId::equals).isPresent())
                .findFirst().orElseThrow();
    }

    private MarketThesis scan() {
        return scan(TradeabilityEvidenceProfile.FOREX_QUOTE_BASIC);
    }

    private MarketThesis scan(TradeabilityEvidenceProfile profile) {
        run(profile);
        assertThat(theses).hasSize(1);
        return theses.values().iterator().next();
    }

    private void run(TradeabilityEvidenceProfile profile) {
        IntelligenceAnalysisRequest request = new IntelligenceAnalysisRequest(
                executionId, marketId, AnalysisExecutionMode.ACTIVE, "scan",
                environment.context().tradingAccountId(), UUID.randomUUID(), UUID.randomUUID(),
                SCAN_REQUESTED_AT, EvidenceAcquisitionPolicy.LIVE_CURRENT)
                .withTradeabilityEvidenceProfile(profile);
        AnalysisStrategyRegistry strategies = new AnalysisStrategyRegistry(
                List.of(new ActiveAnalysisStrategy(Duration.ofSeconds(10))));
        executions.save(AnalysisExecution.requested(
                executionId, new IdempotencyKey("scan-to-plan"),
                new AnalysisExecutionPolicyFactory().from(strategies.strategy(request.mode()).plan(request)),
                SCAN_REQUESTED_AT, List.of(),
                new AnalysisExecutionProvenance(marketId, request.mode(), request.objective(), "v1",
                        request.accountId(), request.scanId(), request.scanMarketId(),
                        request.evaluationCutoff(), request.evidencePolicy(), profile),
                new AnalysisTraceMetadata(List.of()))
                .transitionTo(AnalysisExecutionStatus.ACCEPTED, SCAN_REQUESTED_AT));

        var capabilityExecutions = new InMemoryCapabilityExecutionRepository();
        var artifacts = new InMemoryCapabilityArtifactPersistenceAdapter();
        var observations = new InMemoryObservationRepository();
        TrendContextProfile profileRoles = roles();
        var coordinator = new CapabilityAnalysisCoordinator(
                strategies, contexts(profileRoles), artifacts,
                new ExecutionPlanner(capabilities(profileRoles), new ArtifactAdapterRegistry(), CLOCK),
                new ExecutionEngine(capabilityExecutor, capabilityExecutions, artifacts,
                        new BackoffCalculator(), (duration, token) -> token.throwIfCancellationRequested(), CLOCK),
                CLOCK);
        var dispatcher = new LocalAnalysisExecutionDispatcher(
                executions, coordinator, pipeline(profileRoles, capabilityExecutions, observations), dispatchExecutor);
        dispatcher.dispatch(executionId, request);
        dispatchExecutor.shutdown();
        try {
            assertThat(dispatchExecutor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private IntelligenceContextAssembler contexts(TrendContextProfile roles) {
        var sections = new MarketDataSectionFactory(Duration.ofSeconds(30), CLOCK);
        return new IntelligenceContextAssembler(List.of(
                new MarketIdentityContextContributor(marketData, sections),
                new MarketSnapshotContextContributor(marketData, sections),
                new HistoricalOhlcContextContributor(marketData, sections),
                new TrendContextRoleHistoryContextContributor(
                        marketData, new TrendContextInputMapper(), roles, CLOCK),
                new NewsContextContextContributor(news, marketData)), CLOCK);
    }

    private CapabilityRegistry capabilities(TrendContextProfile roles) {
        CapabilityRegistry registry = new CapabilityRegistry();
        registry.register(new TrendContextAnalysisCapability(
                new TrendContextInputMapper(), new TrendContextEngine(), roles));
        registry.register(new MarketStructureAnalysisCapability(
                new TrendContextInputMapper(), roles));
        registry.register(new SpreadAnalysisCapability());
        registry.register(new OhlcRangeAnalysisCapability());
        registry.register(new OhlcMomentumAnalysisCapability());
        registry.register(new TradeabilityAnalysisCapability());
        return registry;
    }

    private ProductionIntelligencePipeline pipeline(
            TrendContextProfile roles, InMemoryCapabilityExecutionRepository capabilityExecutions,
            InMemoryObservationRepository observations) {
        JpaIntelligencePipelineRunRepository runs = mock(JpaIntelligencePipelineRunRepository.class);
        when(runs.findByAnalysisExecutionIdAndPipelineVersion(any(), any())).thenReturn(Optional.empty());
        when(runs.save(any())).thenAnswer(call -> call.getArgument(0));
        JpaPipelineRunClaimService claims = mock(JpaPipelineRunClaimService.class);
        when(claims.create(any(), any(), any())).thenAnswer(call -> JpaIntelligencePipelineRunEntity.running(
                call.getArgument(0), call.getArgument(1), call.getArgument(2)));
        BuiltinStrategies builtins = new BuiltinStrategies();
        StrategyDefinitionRepository definitions = mock(StrategyDefinitionRepository.class);
        when(definitions.findAll()).thenReturn(List.of(builtins.legacyOhlcTrend()));
        StrategyMatchRepository matches = mock(StrategyMatchRepository.class);
        when(matches.save(any())).thenAnswer(call -> call.getArgument(0));
        LiveStrategyEvaluationRunner runner = BuiltinStrategyTestRunner.create(builtins);
        return new ProductionIntelligencePipeline(
                new ObservationBuilder(capabilityExecutions, observations, new ObservationFactory(), CLOCK),
                new OpportunityEngine(observations, Collection::isEmpty, environment.opportunities(),
                        new DeterministicOpportunityFusionPolicy(),
                        new OpportunityDeduplicationPolicy(Duration.ofMinutes(15)),
                        new OpportunityLifecyclePolicy(), new OpportunityFactory(),
                        () -> new OpportunityId(UUID.randomUUID()), CLOCK),
                marketData, runs, claims, CLOCK, runner, new ShadowStrategyParityMonitor(runner),
                new StrategyMatchPersister(matches, CLOCK), new StrategyMatchOpportunityFactory(), definitions,
                new TrendContextEvidenceSelector(observations, capabilityExecutions),
                new MarketThesisComposer(CLOCK, roles), thesisRepository());
    }

    private MarketThesisRepository thesisRepository() {
        MarketThesisRepository repository = mock(MarketThesisRepository.class);
        when(repository.saveIfAbsent(any())).thenAnswer(call -> {
            MarketThesis thesis = call.getArgument(0);
            theses.put(thesis.id(), thesis);
            return thesis;
        });
        when(repository.findByIdAndVersion(any(), anyLong()))
                .thenAnswer(call -> Optional.ofNullable(theses.get(call.<UUID>getArgument(0))));
        return repository;
    }

    private static TrendContextProfile roles() {
        Map<TrendContextRole, TrendContextRoleDefinition> roles = new EnumMap<>(TrendContextRole.class);
        roles.put(TrendContextRole.BIAS, new TrendContextRoleDefinition(
                TrendContextRole.BIAS, "FOUR_HOURS", Duration.ofHours(4), true, 60, 60));
        roles.put(TrendContextRole.SETUP, new TrendContextRoleDefinition(
                TrendContextRole.SETUP, "ONE_HOUR", Duration.ofHours(1), true, 60, 60));
        roles.put(TrendContextRole.TRIGGER, new TrendContextRoleDefinition(
                TrendContextRole.TRIGGER, "FIFTEEN_MINUTES", Duration.ofMinutes(15), false, 60, 60));
        return TrendContextProfile.conservativeSwingV1(roles);
    }

    private void market(String symbol, String base, String quote, String productType) {
        MarketResponse market = new MarketResponse(marketId, "CTRADER", symbol, base, quote, productType,
                new MarketResponse.MarketStateResponse("OPEN", true, null, NOW.minus(Duration.ofHours(6))));
        when(marketData.findMarket(marketId)).thenReturn(market);
        when(marketData.findAllMarkets()).thenReturn(List.of(market));
    }

    private void quoteAt(Instant occurredAt, String status) {
        when(marketData.findPriceSnapshots(any())).thenReturn(List.of(new MarketPriceSnapshotResponse(
                marketId, "EUR/USD", null, new BigDecimal("1.17000"), new BigDecimal("1.17006"), true,
                occurredAt, status, "quote-1", 1L, occurredAt)));
    }

    private void calendar(String status, List<NewsClient.NewsEventResponse> events) {
        calendar(status, events, List.of("EUR"));
    }

    private void calendar(String status, List<NewsClient.NewsEventResponse> events, List<String> uncovered) {
        when(news.findContext(marketId, List.of("EUR", "USD"))).thenReturn(new NewsClient.NewsContextResponse(
                status, events, List.of(), events.isEmpty() ? null : NOW.minus(Duration.ofDays(1)),
                CALENDAR_READ_AT, null, uncovered));
    }

    private static NewsClient.NewsEventResponse event(Instant scheduledAt, String impact) {
        return new NewsClient.NewsEventResponse(UUID.randomUUID(), "xoomar", "bls", "event", "CPI", "inflation",
                scheduledAt, null, List.of("USD"), impact, "SCHEDULED", null, null, null, "%",
                NOW.minus(Duration.ofDays(1)), CALENDAR_READ_AT, "xoomar-v1");
    }

    /** Rising waves: eight candles up, four smaller ones down, and a faster rising end. */
    private List<OhlcResponse> risingCandles(String interval, int limit) {
        Duration duration = switch (interval) {
            case "FOUR_HOURS" -> Duration.ofHours(4);
            case "ONE_HOUR" -> Duration.ofHours(1);
            default -> Duration.ofMinutes(15);
        };
        long seconds = duration.toSeconds();
        Instant formingOpen = Instant.ofEpochSecond(Math.floorDiv(NOW.getEpochSecond(), seconds) * seconds);
        List<OhlcResponse> candles = new ArrayList<>();
        BigDecimal unit = new BigDecimal("0.0002");
        BigDecimal halfUnit = new BigDecimal("0.0001");
        BigDecimal price = new BigDecimal("1.17").subtract(unit.multiply(BigDecimal.valueOf(limit)));
        for (int index = 0; index < limit; index++) {
            int remaining = limit - 1 - index;
            Instant open = formingOpen.minus(duration.multipliedBy(remaining));
            boolean falling = remaining > 8 && (remaining - 9) % 12 < 4;
            BigDecimal step = unit.multiply(new BigDecimal(falling ? "-1.5" : remaining <= 4 ? "2.5" : "2"));
            BigDecimal close = price.add(step);
            Instant closeAt = open.plus(duration);
            candles.add(new OhlcResponse(marketId, "CTRADER", "EUR/USD", interval, open, closeAt,
                    price, price.max(close).add(falling ? halfUnit : unit),
                    price.min(close).subtract(falling ? unit : halfUnit), close, BigDecimal.TEN,
                    null, null, !closeAt.isAfter(NOW), open, false, "ctrader", NOW.minusSeconds(1)));
            price = close;
        }
        return candles;
    }

    private static List<String> codes(MarketThesis thesis) {
        return thesis.evidence().stream().map(MarketThesisEvidence::reference).toList();
    }

    private static List<String> blocking(MarketThesis thesis) {
        return thesis.evidence().stream()
                .filter(value -> value.role() == MarketThesisEvidenceRole.CONTRADICTING
                        || value.role() == MarketThesisEvidenceRole.MISSING && value.required())
                .map(value -> value.source() + ":" + value.reference() + ":" + value.availability()
                        + ":" + value.explanation()).toList();
    }
}
