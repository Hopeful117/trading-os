package com.hope.trading.market_data.exception;

/** No promotable order-book replay exists for the requested market, depth and cutoff. */
public class OrderBookReplayUnavailableException extends IllegalArgumentException {
    public OrderBookReplayUnavailableException(String message) {
        super(message);
    }
}
