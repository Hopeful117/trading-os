package com.hope.trading.trading_core.broker.synchronization;

import feign.FeignException;

import java.util.List;

/** Reads the reason the Broker Service gives when it refuses an account snapshot. */
public final class BrokerRefusal {
    public static final String SNAPSHOT_DEFERRED = "BROKER_SNAPSHOT_DEFERRED";
    public static final String AUTOMATIC_LIMIT_REACHED = "BROKER_AUTOMATIC_LIMIT_REACHED";
    public static final String AUTHORIZATION_REQUIRED = "BROKER_AUTHORIZATION_REQUIRED";
    public static final String OTHER = "BROKER_PROVIDER_CONFLICT";

    private static final List<String> KNOWN =
            List.of(SNAPSHOT_DEFERRED, AUTOMATIC_LIMIT_REACHED, AUTHORIZATION_REQUIRED);

    private BrokerRefusal() {
    }

    public static String codeOf(Throwable failure) {
        if (!(failure instanceof FeignException.Conflict conflict)) return OTHER;
        String content = conflict.contentUTF8();
        if (content == null) return OTHER;
        return KNOWN.stream().filter(code -> content.contains('"' + code + '"')).findFirst().orElse(OTHER);
    }
}
