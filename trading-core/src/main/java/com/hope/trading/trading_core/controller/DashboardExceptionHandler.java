package com.hope.trading.trading_core.controller;

import com.hope.trading.trading_core.broker.synchronization.BrokerRefusal;
import com.hope.trading.trading_core.dashboard.service.DashboardSnapshotDeferredException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice(assignableTypes = DashboardController.class)
public class DashboardExceptionHandler {
    @ExceptionHandler(DashboardSnapshotDeferredException.class)
    public ResponseEntity<Map<String, Object>> snapshotDeferred(DashboardSnapshotDeferredException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("code", BrokerRefusal.SNAPSHOT_DEFERRED, "message", exception.getMessage(),
                        "detail", BrokerRefusal.sentence(BrokerRefusal.SNAPSHOT_DEFERRED),
                        "nextStep", BrokerRefusal.nextStep(BrokerRefusal.SNAPSHOT_DEFERRED).name()));
    }
}
