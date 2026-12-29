package com.hope.trading.market_intelligence.application.capability;

import com.hope.trading.market_intelligence.domain.marketstructure.*;
import com.hope.trading.market_intelligence.domain.trendcontext.*;

import java.util.List;

/** The confirmed highs and lows of one timeframe, calculated the same way for a scan and for a market reading. */
public final class MarketStructureExtractor {
    private MarketStructureExtractor() {
    }

    public static MarketStructureResult extract(TrendContextAssessmentInput input, TrendContextRoleSeries series) {
        List<TrendContextCandle> candles = series.candles();
        MarketStructureInput structureInput = new MarketStructureInput(
                input.marketId(), input.provider(), input.symbol(), series.interval(),
                candles.stream().map(c -> new MarketStructureCandle(c.openTime(), c.closeTime(), c.high(), c.low(),
                        c.sourceId(), c.sourceOccurredAt(), c.fetchedAt(), c.closed(), c.synthetic(),
                        c.observationId(), c.capturedAt(), c.knownAt(), c.observationFingerprint(),
                         c.normalizationVersion(), c.origin())).toList(),
                series.gapFindings().stream().map(g -> new MarketStructureGap(g.from(), g.to())).toList(),
                input.cutOffAt(), "CONFIRMED_SWING_V1", input.ruleVersion(), input.profile().profileId(),
                input.profile().profileVersion(), parameterFingerprint(input.profile()), input.fingerprint(),
                candles.stream().filter(c -> c.closed() && !c.synthetic()
                                && !c.closeTime().isAfter(input.cutOffAt())).count()
                        < input.profile().pivotRadius() * 2L + 1
                        ? MarketStructureEvidenceStatus.INSUFFICIENT
                        : MarketStructureEvidenceStatus.COMPLETE,
                series.exclusionFindings(), input.profile().pivotRadius(), input.profile().minimumSeparationBars());
        return new MarketStructureEngine().extract(structureInput);
    }

    private static String parameterFingerprint(TrendContextProfile value) {
        return value.profileId() + ":" + value.profileVersion() + ":"
                + value.pivotRadius() + ":" + value.minimumSeparationBars();
    }
}
