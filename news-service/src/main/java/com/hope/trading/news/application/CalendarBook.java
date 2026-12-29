package com.hope.trading.news.application;

import com.hope.trading.news.config.NewsProviderProperties;
import com.hope.trading.news.domain.CalendarAnnouncement;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;

/**
 * Keeps only the last complete read of each calendar source, in memory (Story 0278). An announcement that moved
 * therefore never stays at its old time. After a restart, a source is "not read" until its job has run.
 * The scan and the site do not use it: they keep the stored American calendar.
 */
@Service
public class CalendarBook {
    private static final CalendarRead NEVER_READ =
            new CalendarRead("", null, null, null, java.util.Set.of(), java.util.Set.of(), List.of());

    private final NewsProviderProperties properties;
    private final Map<String, CalendarRead> reads = new ConcurrentSkipListMap<>();

    public CalendarBook(NewsProviderProperties properties) {
        this.properties = properties;
    }

    /** Makes an enabled source visible before its first read. */
    public void register(String source) {
        reads.putIfAbsent(source, NEVER_READ);
    }

    public void publish(CalendarRead read) {
        reads.put(read.source(), read);
    }

    public CalendarSnapshot between(Instant from, Instant to, Instant now) {
        List<SourceState> sources = reads.entrySet().stream()
                .map(entry -> state(entry.getKey(), entry.getValue(), now)).toList();
        List<CalendarAnnouncement> announcements = reads.values().stream()
                .filter(read -> status(read, now) == SourceStatus.AVAILABLE)
                .flatMap(read -> read.announcements().stream())
                .filter(announcement -> isBetween(announcement, from, to))
                .sorted(Comparator.comparing(CalendarBook::sortKey).thenComparing(CalendarAnnouncement::title))
                .toList();
        return new CalendarSnapshot(sources, announcements);
    }

    private SourceState state(String source, CalendarRead read, Instant now) {
        SourceStatus status = status(read, now);
        boolean available = status == SourceStatus.AVAILABLE;
        return new SourceState(source, status, read.readAt(), available ? read.to() : null,
                available ? read.countries().stream().sorted().toList() : List.of(),
                available ? read.coveredCurrencies().stream().sorted().toList() : List.of(),
                properties.attributions().get(source));
    }

    private SourceStatus status(CalendarRead read, Instant now) {
        if (read.readAt() == null) {
            return SourceStatus.NOT_READ;
        }
        return read.readAt().plus(properties.maxAge()).isBefore(now) ? SourceStatus.STALE : SourceStatus.AVAILABLE;
    }

    private static boolean isBetween(CalendarAnnouncement announcement, Instant from, Instant to) {
        if (announcement.scheduledAt() != null) {
            return !announcement.scheduledAt().isBefore(from) && !announcement.scheduledAt().isAfter(to);
        }
        return !announcement.day().isBefore(day(from)) && !announcement.day().isAfter(day(to));
    }

    private static LocalDate day(Instant value) {
        return value.atOffset(ZoneOffset.UTC).toLocalDate();
    }

    private static Instant sortKey(CalendarAnnouncement announcement) {
        return announcement.scheduledAt() != null ? announcement.scheduledAt()
                : announcement.day().atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    public enum SourceStatus { AVAILABLE, STALE, NOT_READ }

    /** Countries and currencies are empty when the source cannot be used: nothing is then covered. */
    public record SourceState(String name, SourceStatus status, Instant readAt, Instant readUntil,
                              List<String> countries, List<String> coveredCurrencies, String attribution) { }

    public record CalendarSnapshot(List<SourceState> sources, List<CalendarAnnouncement> announcements) { }
}
