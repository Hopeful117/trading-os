package com.hope.trading.market_intelligence.application.forecast;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** How far the price can move in the next four hours, from high to low, and how often this was right (Story 0291). */
public record RangeForecast(
        UUID marketId, String provider, String symbol, Instant startsAt, Instant endsAt, String method,
        BigDecimal atr, List<Level> levels, int medianAgainstUsualPercent, int pastWindows, Limits limits,
        AnnouncementCheck announcements, TrackRecord trackRecord
) {
    /** The range stays within {@code range} this many times out of 100. {@code usualRange} is for the same hour. */
    public record Level(int timesOutOf100, BigDecimal range, BigDecimal inAtr, BigDecimal usualRange) { }

    /** What the forecast does not say. */
    public record Limits(boolean givesDirection, boolean announcementsIncluded, boolean holidaysKnown) { }

    public enum TrackStatus { NOT_VERIFIED_YET, BETTER_THAN_USUAL_RANGE, NOT_BETTER_THAN_USUAL_RANGE }

    /**
     * The past forecasts of this market against what happened. Neighbouring forecasts share hours, so they count for
     * fewer independent results than their number.
     */
    public record TrackRecord(TrackStatus status, int verified, int neededToConclude, int notVerifiable, Instant since,
                              List<Seen> seen, BigDecimal gainOverUsualRangePercent,
                              List<ByAnnouncement> byAnnouncement) { }

    /** The verified forecasts kept with this state of the calendar (Story 0319). Older ones have none. */
    public record ByAnnouncement(AnnouncementCheck.Status status, int verified, List<Seen> seen) { }

    /** Stated 80 and seen 79 means that the stated chances were right. */
    public record Seen(int timesOutOf100, BigDecimal seenOutOf100) { }
}
