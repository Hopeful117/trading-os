package com.hope.trading.market_data.exception;

import com.hope.trading.market_data.ctrader.CTraderMarketRefusedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.Map;

@RestControllerAdvice
public class MarketDataExceptionHandler {
    @ExceptionHandler(MarketDataProviderException.class)
    public ResponseEntity<Map<String, String>> handleProviderFailure(MarketDataProviderException exception) {
        return Refusals.body(HttpStatus.SERVICE_UNAVAILABLE.value(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(OrderBookReplayUnavailableException.class)
    public ResponseEntity<Map<String, String>> handleUnavailableReplay(OrderBookReplayUnavailableException exception) {
        return Refusals.body(HttpStatus.CONFLICT.value(), "ORDER_BOOK_REPLAY_UNAVAILABLE", exception.getMessage());
    }

    @ExceptionHandler(CTraderMarketRefusedException.class)
    public ResponseEntity<Map<String, String>> handleRefusedMarket(CTraderMarketRefusedException exception) {
        return Refusals.body(exception.status(), exception.code(), exception.getMessage());
    }

    @ExceptionHandler(UnsupportedOperationException.class)
    public ResponseEntity<Map<String, String>> handleUnsupportedOperation() {
        return Refusals.body(HttpStatus.NOT_IMPLEMENTED.value(), "MARKET_DATA_NOT_SUPPORTED", null);
    }
}
