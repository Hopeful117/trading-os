package com.hope.trading.trading_core.broker.synchronization;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AutomaticSynchronizationAttemptRepository
        extends JpaRepository<AutomaticSynchronizationAttempt, UUID> {
}
