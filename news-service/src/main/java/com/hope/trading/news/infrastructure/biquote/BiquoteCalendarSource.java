package com.hope.trading.news.infrastructure.biquote;

import com.hope.trading.news.application.CalendarRead;
import com.hope.trading.news.config.BiquoteProperties;
import com.hope.trading.news.domain.AnnouncementState;
import com.hope.trading.news.domain.AnnouncementState.TimePrecision;
import com.hope.trading.news.domain.CalendarAnnouncement;
import com.hope.trading.news.domain.ImpactLevel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Reads the public calendar of biquote. A read is complete or it fails: a part of it is never presented as whole. */
@Component
@ConditionalOnProperty(prefix = "news.biquote", name = "enabled", havingValue = "true")
public class BiquoteCalendarSource {
    static final String SOURCE_NAME = "biquote";
    static final int LIMIT = 500;
    private static final Duration SLICE = Duration.ofDays(14);
    /** Every country read, with its currency. The first country of a currency is the one it cannot do without. */
    private static final Map<String, List<String>> COUNTRIES_BY_CURRENCY = Map.of(
            "EUR", List.of("EU", "DE", "FR", "IT", "ES"),
            "GBP", List.of("GB"));

    private final RestClient client;

    @Autowired
    public BiquoteCalendarSource(RestClient.Builder builder, BiquoteProperties properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(10));
        // The builder is shared with the other sources, so it must not be changed.
        this.client = builder.clone().requestFactory(requestFactory).baseUrl(properties.baseUrl().toString()).build();
    }

    BiquoteCalendarSource(RestClient client) {
        this.client = client;
    }

    public CalendarRead read(Instant from, Instant to, Instant now) {
        Set<String> offered = body("/api/calendar/countries", new ParameterizedTypeReference<List<Country>>() { })
                .stream().filter(Objects::nonNull).map(Country::code).filter(Objects::nonNull)
                .map(code -> code.toUpperCase(Locale.ROOT)).collect(Collectors.toSet());
        Set<String> countries = new LinkedHashSet<>();
        Set<String> currencies = new LinkedHashSet<>();
        List<CalendarAnnouncement> announcements = new ArrayList<>();
        COUNTRIES_BY_CURRENCY.forEach((currency, wanted) -> {
            for (String country : wanted) {
                if (offered.contains(country)) {
                    announcements.addAll(announcements(country, currency, from, to));
                    countries.add(country);
                }
            }
            if (countries.contains(wanted.getFirst())) {
                currencies.add(currency);
            }
        });
        if (currencies.isEmpty()) {
            throw new IllegalStateException("The calendar offers none of the expected countries");
        }
        return new CalendarRead(SOURCE_NAME, now, from, to, countries, currencies, announcements);
    }

    private List<CalendarAnnouncement> announcements(String country, String currency, Instant from, Instant to) {
        return releases(country, from, to).stream()
                .map(release -> announcement(release, country, currency)).toList();
    }

    /**
     * The same calendar for the history (Story 0318), in slices short enough for one answer. An entry without name
     * or time cannot be kept and is left out.
     */
    List<AnnouncementState> states(String country, String currency, Instant from, Instant to) {
        List<AnnouncementState> states = new ArrayList<>();
        for (Instant start = from; start.isBefore(to); start = start.plus(SLICE)) {
            Instant end = start.plus(SLICE).isBefore(to) ? start.plus(SLICE) : to;
            releases(country, start, end).stream()
                    .filter(release -> release != null && release.time() != null && release.name() != null
                            && !release.name().isBlank())
                    .map(release -> state(release, country, currency))
                    .forEach(states::add);
        }
        // Both ends of a slice are included, so an announcement on a limit comes twice.
        return states.stream().distinct().toList();
    }

    private List<Release> releases(String country, Instant from, Instant to) {
        List<Release> releases = body("/api/calendar?from=" + from + "&to=" + to + "&countries=" + country
                + "&limit=" + LIMIT, new ParameterizedTypeReference<List<Release>>() { });
        if (releases.size() >= LIMIT) {
            throw new IllegalStateException("The calendar of " + country + " is longer than one answer");
        }
        return releases;
    }

    private static AnnouncementState state(Release release, String country, String currency) {
        Instant time = OffsetDateTime.parse(release.time()).toInstant();
        TimePrecision precision = switch (release.timeMode() == null ? ""
                : release.timeMode().toLowerCase(Locale.ROOT)) {
            case "exact" -> TimePrecision.EXACT;
            case "tentative" -> TimePrecision.TENTATIVE;
            default -> TimePrecision.DAY;
        };
        String id = release.id() != null ? release.id() : country + "|" + release.name() + "|" + release.time();
        return new AnnouncementState(SOURCE_NAME, id, release.eventId(), release.name(), null, country,
                List.of(currency), release.period(), time, precision, importance(release.importance()),
                text(release.previous()), text(release.revisedPrevious()), text(release.forecast()),
                text(release.actual()), release.unit(), release.multiplier());
    }

    private <T> List<T> body(String uri, ParameterizedTypeReference<List<T>> type) {
        List<T> body = client.get().uri(uri).retrieve().body(type);
        if (body == null) {
            throw new IllegalStateException("The calendar gave an empty answer");
        }
        return body;
    }

    private static CalendarAnnouncement announcement(Release release, String country, String currency) {
        if (release == null || release.time() == null || release.name() == null || release.name().isBlank()) {
            throw new IllegalStateException("The calendar of " + country + " has an announcement without name or time");
        }
        Instant time = OffsetDateTime.parse(release.time()).toInstant();
        // Any other mode means that only the date is real.
        boolean exact = "exact".equalsIgnoreCase(release.timeMode());
        return new CalendarAnnouncement(SOURCE_NAME, release.name(), null, country, month(release.period()),
                time.atOffset(ZoneOffset.UTC).toLocalDate(), exact ? time : null, importance(release.importance()),
                List.of(currency), text(release.previous()), text(release.forecast()), text(release.actual()),
                Stream.of(release.unit(), release.multiplier())
                        .filter(value -> value != null && !value.isBlank() && !"none".equalsIgnoreCase(value))
                        .collect(Collectors.collectingAndThen(Collectors.joining(", "),
                                value -> value.isEmpty() ? null : value)));
    }

    private static String month(String period) {
        return period == null || period.length() < 7 ? null : period.substring(0, 7);
    }

    private static String text(BigDecimal value) {
        return value == null ? null : value.toPlainString();
    }

    private static ImpactLevel importance(String value) {
        return switch (value == null ? "" : value.toLowerCase(Locale.ROOT)) {
            case "low" -> ImpactLevel.LOW;
            case "medium" -> ImpactLevel.MEDIUM;
            case "high" -> ImpactLevel.HIGH;
            default -> ImpactLevel.UNKNOWN;
        };
    }

    record Country(String code) { }

    record Release(String id, String eventId, String time, String period, String name, String importance, String unit,
                   String multiplier, BigDecimal actual, BigDecimal forecast, BigDecimal previous,
                   BigDecimal revisedPrevious, String timeMode) { }
}
