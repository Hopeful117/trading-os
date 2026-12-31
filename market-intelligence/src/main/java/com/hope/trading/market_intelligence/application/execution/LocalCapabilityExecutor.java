package com.hope.trading.market_intelligence.application.execution;

import com.hope.trading.market_intelligence.domain.capability.*;

import java.time.Duration;
import java.util.concurrent.*;

public class LocalCapabilityExecutor implements CapabilityExecutor, AutoCloseable {
    private final ExecutorService executor;
    private final ExecutorService aiExecutor;
    public LocalCapabilityExecutor(int parallelism) {
        this(parallelism, 1);
    }

    /**
     * AI capabilities wait tens of seconds for a model: they have their own threads, so that they never
     * hold those of the deterministic capabilities.
     */
    public LocalCapabilityExecutor(int parallelism, int aiParallelism) {
        if (parallelism < 1 || aiParallelism < 1) {
            throw new IllegalArgumentException("Parallelism must be positive");
        }
        executor = Executors.newFixedThreadPool(parallelism);
        aiExecutor = Executors.newFixedThreadPool(aiParallelism);
    }

    @Override public CapabilityExecutionHandle submit(
            Capability capability, CapabilityContext context) {
        boolean ai = capability.metadata().category() == CapabilityCategory.AI;
        CountDownLatch started = new CountDownLatch(1);
        Future<CapabilityResult> future = (ai ? aiExecutor : executor).submit(() -> {
            started.countDown();
            return capability.execute(context);
        });
        return new CapabilityExecutionHandle() {
            @Override public CapabilityResult await(Duration timeout)
                    throws InterruptedException, ExecutionException, TimeoutException {
                // The time limit of an AI capability does not include its wait for a free thread.
                while (ai && !future.isDone() && !started.await(100, TimeUnit.MILLISECONDS)) {
                    // still queued
                }
                return future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            }
            @Override public void cancel() { future.cancel(true); }
        };
    }

    @Override public void close() {
        executor.shutdownNow();
        aiExecutor.shutdownNow();
    }
}
