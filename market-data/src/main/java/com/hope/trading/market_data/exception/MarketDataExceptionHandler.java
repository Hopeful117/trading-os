package com.hope.trading.market_data.exception;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class MarketDataExceptionHandler {
    @ExceptionHandler(MarketDataProviderException.class)
    public ResponseEntity<ProviderError> handleProviderFailure(MarketDataProviderException exception) {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(new ProviderError(exception.code(), exception.getMessage()));
    }

    @ExceptionHandler(OrderBookReplayUnavailableException.class)
    public ResponseEntity<ProviderError> handleUnavailableReplay(OrderBookReplayUnavailableException exception) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(new ProviderError("ORDER_BOOK_REPLAY_UNAVAILABLE", exception.getMessage()));
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    public ResponseEntity<Void> handleUnsupportedOperation() {
        return ResponseEntity.status(HttpStatus.NOT_IMPLEMENTED).build();
    }

    public record ProviderError(String code, String message) {
    }
}
