package com.hope.trading.market_intelligence.application.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/** The chances out of 100 that some distances are reached in four hours, and how often such chances were right. */
public record TouchChances(Instant startsAt, Instant endsAt, List<Integer> outOf100, Record trackRecord,
                           AnnouncementCheck announcements) {
    public enum Status { NOT_VERIFIED_YET, BETTER_THAN_USUAL, NOT_BETTER_THAN_USUAL }

    /** Neighbouring hours share prices, so they count for fewer independent results than their number. */
    public record Record(Status status, int verified, int neededToConclude, List<Seen> seen) { }

    /** For moves of this number of ATR, up and down: the average chance stated, and how often it happened. */
    public record Seen(BigDecimal distanceInAtr, BigDecimal statedOutOf100, BigDecimal seenOutOf100) { }
}
