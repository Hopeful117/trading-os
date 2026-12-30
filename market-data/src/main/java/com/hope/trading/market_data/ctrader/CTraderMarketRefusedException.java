package com.hope.trading.market_data.ctrader;

/** A market of the account that cannot be listed or added, with the code of its sentence (ADR-108). */
public final class CTraderMarketRefusedException extends RuntimeException {
    private final int status;
    private final String code;

    public CTraderMarketRefusedException(int status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public int status() {
        return status;
    }

    public String code() {
        return code;
    }
}
