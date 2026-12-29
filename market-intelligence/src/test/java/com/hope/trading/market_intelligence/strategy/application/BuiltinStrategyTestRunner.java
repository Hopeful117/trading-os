package com.hope.trading.market_intelligence.strategy.application;

import java.util.List;

/** Runs the production evaluator of the legacy strategy, which is package-private. */
public final class BuiltinStrategyTestRunner {
    private BuiltinStrategyTestRunner() {
    }

    public static LiveStrategyEvaluationRunner create(BuiltinStrategies builtins) {
        return new LiveStrategyEvaluationRunner(
                new StrategyEvaluationContextFactory(),
                new StrategyEvaluationService(new StrategyEvaluatorRegistry(
                        List.of(new LegacyOhlcTrendEvaluator()))), builtins);
    }
}
