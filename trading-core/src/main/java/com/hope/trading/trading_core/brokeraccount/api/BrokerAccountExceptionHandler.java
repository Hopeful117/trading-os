package com.hope.trading.trading_core.brokeraccount.api;

import com.hope.trading.trading_core.api.Refusals;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountNotFoundException;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountOwnershipException;
import com.hope.trading.trading_core.brokeraccount.application.BrokerAccountSnapshotIncompleteException;
import com.hope.trading.trading_core.broker.synchronization.BrokerRefusal;
import com.hope.trading.trading_core.controller.AccountFreshnessController;
import com.hope.trading.trading_core.controller.AccountSynchronizationV2Controller;
import com.hope.trading.trading_core.brokeraccount.domain.InvalidBrokerConnectionTransitionException;
import feign.FeignException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = {
        BrokerAccountController.class,
        BrokerAccountProvisioningController.class,
        InternalBrokerAccountController.class,
        AccountSynchronizationV2Controller.class,
        AccountFreshnessController.class
})
public class BrokerAccountExceptionHandler {
    @ExceptionHandler({BrokerAccountNotFoundException.class, BrokerAccountOwnershipException.class})
    ResponseEntity<ProblemDetail> notFound(RuntimeException exception) {
        return Refusals.problem(HttpStatus.NOT_FOUND, "BROKER_ACCOUNT_NOT_FOUND");
    }

    @ExceptionHandler(InvalidBrokerConnectionTransitionException.class)
    ResponseEntity<ProblemDetail> conflict(InvalidBrokerConnectionTransitionException exception) {
        return Refusals.problem(HttpStatus.CONFLICT, "BROKER_CONNECTION_STATE_CONFLICT");
    }

    @ExceptionHandler(BrokerAccountSnapshotIncompleteException.class)
    ResponseEntity<ProblemDetail> snapshotIncomplete(BrokerAccountSnapshotIncompleteException exception) {
        ResponseEntity<ProblemDetail> response =
                Refusals.problem(HttpStatus.CONFLICT, "BROKER_ACCOUNT_SNAPSHOT_INCOMPLETE");
        ProblemDetail detail = response.getBody();
        detail.setProperty("completeness", exception.completeness());
        detail.setProperty("freshness", exception.freshness());
        detail.setProperty("reasons", exception.reasons());
        return response;
    }

    @ExceptionHandler(FeignException.Conflict.class)
    ResponseEntity<ProblemDetail> snapshotDeferred(FeignException.Conflict exception) {
        String code = BrokerRefusal.codeOf(exception);
        ProblemDetail detail = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT,
                BrokerRefusal.sentence(code));
        detail.setProperty("code", code);
        detail.setProperty("nextStep", BrokerRefusal.nextStep(code).name());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(detail);
    }
}
