package com.hope.trading.market_intelligence.adapter.web;

import com.hope.trading.market_intelligence.adapter.web.OpportunityStrategyResponse.ValidationState;
import com.hope.trading.market_intelligence.application.port.TradingOpportunityRepository;
import com.hope.trading.market_intelligence.domain.opportunity.TradingOpportunity;
import com.hope.trading.market_intelligence.strategy.application.BuiltinStrategies;
import com.hope.trading.market_intelligence.strategy.application.StrategyDefinitionRepository;
import com.hope.trading.market_intelligence.strategy.application.StrategyMatchRepository;
import com.hope.trading.market_intelligence.strategy.domain.StrategyDefinition;
import com.hope.trading.market_intelligence.strategy.domain.StrategyMatch;
import com.hope.trading.market_intelligence.strategy.domain.ValidationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class OpportunityStrategyReaderTest {
    private final StrategyMatchRepository matches = mock(StrategyMatchRepository.class);
    private final StrategyDefinitionRepository definitions = mock(StrategyDefinitionRepository.class);
    private final OpportunityStrategyReader reader = new OpportunityStrategyReader(matches, definitions);
    private final StrategyDefinition legacy = new BuiltinStrategies().legacyOhlcTrend();
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private List<TradingOpportunity> opportunities;

    @BeforeEach
    void setUp() {
        opportunities = List.of(opportunity(first), opportunity(second));
        List<StrategyMatch> found = List.of(match(first), match(second));
        when(matches.findByIds(any())).thenReturn(found);
    }

    @Test
    void readsTheSavedStateOnceForEachStrategyVersion() {
        when(definitions.find(legacy.strategyId(), legacy.version())).thenReturn(Optional.of(legacy));

        var result = reader.read(opportunities);

        assertThat(result).containsOnlyKeys(first, second);
        assertThat(result.get(first)).isEqualTo(new OpportunityStrategyResponse(
                legacy.strategyId().value(), legacy.version(), "Legacy OHLC Trend",
                ValidationState.UNVALIDATED));
        verify(definitions, times(1)).find(any(), anyInt());
    }

    @Test
    void reportsAValidatedStrategyOnlyWhenItsSavedStateSaysSo() {
        StrategyDefinition validated = mock(StrategyDefinition.class);
        when(validated.strategyId()).thenReturn(legacy.strategyId());
        when(validated.validationStatus()).thenReturn(ValidationStatus.VALIDATED);
        when(definitions.find(any(), anyInt())).thenReturn(Optional.of(validated));

        assertThat(reader.read(opportunities).get(first).validationStatus())
                .isEqualTo(ValidationState.VALIDATED);
    }

    @Test
    void aMissingStrategyIsUnknown() {
        when(definitions.find(any(), anyInt())).thenReturn(Optional.empty());

        var strategy = reader.read(opportunities).get(first);

        assertThat(strategy.validationStatus()).isEqualTo(ValidationState.UNKNOWN);
        assertThat(strategy.strategyId()).isEqualTo(legacy.strategyId().value());
    }

    @Test
    void aReadingFailureDoesNotHideTheOpportunityAndIsUnknown() {
        when(definitions.find(any(), anyInt())).thenThrow(new IllegalStateException("database"));
        UUID id = UUID.randomUUID();
        TradingOpportunityRepository repository = mock(TradingOpportunityRepository.class);
        TradingOpportunity opportunity = com.hope.trading.market_intelligence.application.opportunity
                .OpportunityTestFixtures.opportunity(
                        new com.hope.trading.market_intelligence.domain.opportunity.OpportunityId(id), 1,
                        com.hope.trading.market_intelligence.domain.opportunity.OpportunityStatus.ACTIVE,
                        new com.hope.trading.market_intelligence.domain.opportunity.OpportunityScore(
                                java.math.BigDecimal.TEN),
                        com.hope.trading.market_intelligence.application.opportunity.OpportunityTestFixtures.NOW);
        when(repository.findLatest(any())).thenReturn(Optional.of(opportunity));

        assertThat(reader.read(opportunities)).isEmpty();
        var response = new OpportunityController(repository, null, null, reader).latest(id).getBody();
        assertThat(response).isNotNull();
        assertThat(response.strategy().validationStatus()).isEqualTo(ValidationState.UNKNOWN);
    }

    @Test
    void readsNothingWithoutAStrategyMatch() {
        TradingOpportunity manual = mock(TradingOpportunity.class);
        when(manual.strategyMatchId()).thenReturn(Optional.empty());

        assertThat(reader.read(List.of(manual))).isEmpty();
        verifyNoInteractions(matches);
    }

    private TradingOpportunity opportunity(UUID matchId) {
        TradingOpportunity value = mock(TradingOpportunity.class);
        when(value.strategyMatchId()).thenReturn(Optional.of(matchId));
        return value;
    }

    private StrategyMatch match(UUID matchId) {
        StrategyMatch value = mock(StrategyMatch.class);
        when(value.matchId()).thenReturn(matchId);
        when(value.strategyId()).thenReturn(legacy.strategyId());
        when(value.strategyVersion()).thenReturn(legacy.version());
        return value;
    }
}
