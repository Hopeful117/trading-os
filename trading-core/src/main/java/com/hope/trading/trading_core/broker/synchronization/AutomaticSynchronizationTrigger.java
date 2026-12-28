package com.hope.trading.trading_core.broker.synchronization;

import jakarta.annotation.PreDestroy;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Timer of the automatic synchronization. The work runs on its own thread, because a slow broker
 * answer would otherwise delay the other scheduled tasks, such as Challenge monitoring.
 */
@Component
@ConditionalOnProperty(prefix = "trading.automatic-synchronization", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class AutomaticSynchronizationTrigger {
    private final AutomaticAccountSynchronizationService synchronization;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("automatic-synchronization").factory());
    private final AtomicBoolean running = new AtomicBoolean();

    public AutomaticSynchronizationTrigger(AutomaticAccountSynchronizationService synchronization) {
        this.synchronization = synchronization;
    }

    /** Looks for due accounts in the database; the broker is called only for an account that is due. */
    @Scheduled(initialDelayString = "${trading.automatic-synchronization.check-interval-ms:15000}",
            fixedDelayString = "${trading.automatic-synchronization.check-interval-ms:15000}")
    public void trigger() {
        if (!running.compareAndSet(false, true)) return;
        executor.execute(() -> {
            try {
                synchronization.synchronizeDueAccounts();
            } finally {
                running.set(false);
            }
        });
    }

    @PreDestroy
    void stop() {
        executor.shutdown();
    }

    @Configuration
    @EnableConfigurationProperties(AutomaticSynchronizationProperties.class)
    static class PropertiesConfiguration {
    }
}
