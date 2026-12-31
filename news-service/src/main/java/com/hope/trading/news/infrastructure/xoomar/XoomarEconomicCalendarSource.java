package com.hope.trading.news.infrastructure.xoomar;

import com.hope.trading.news.application.CalendarBook;
import com.hope.trading.news.application.CalendarHistory;
import com.hope.trading.news.application.CalendarRead;
import com.hope.trading.news.application.EconomicCalendarSourcePort;
import com.hope.trading.news.config.XoomarProperties;
import com.hope.trading.news.domain.AnnouncementState;
import com.hope.trading.news.domain.AnnouncementState.TimePrecision;
import com.hope.trading.news.domain.CalendarAnnouncement;
import com.hope.trading.news.domain.EconomicEvent;
import com.hope.trading.news.domain.EconomicEventStatus;
import com.hope.trading.news.domain.ImpactLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatusCode;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Duration;
import java.time.ZoneOffset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

@Component
@ConditionalOnProperty(prefix = "news.xoomar", name = "enabled", havingValue = "true")
public class XoomarEconomicCalendarSource implements EconomicCalendarSourcePort {
    private static final Logger log = LoggerFactory.getLogger(XoomarEconomicCalendarSource.class);
    private static final String SOURCE_NAME = "xoomar";
    private static final String NORMALIZATION_VERSION = "xoomar-v1";

    /** XOOMAR documents its coverage as US releases from these agencies only. */
    private static final Set<String> US_AGENCIES = Set.of("bls", "bea", "census", "fed", "dol", "treasury");
    private static final String US_CURRENCY = "USD";

    private final RestClient client;
    private final CalendarBook book;
    private final CalendarHistory history;

    @Autowired
    public XoomarEconomicCalendarSource(RestClient.Builder restClientBuilder,
                                       XoomarProperties properties, CalendarBook book,
                                       CalendarHistory history) {
        properties.validate();
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(Duration.ofSeconds(5));
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.client = restClientBuilder
                .requestFactory(requestFactory)
                .baseUrl(properties.baseUrl().toString())
                .build();
        this.book = book;
        this.history = history;
        book.register(SOURCE_NAME);
    }

    XoomarEconomicCalendarSource(RestClient client, CalendarBook book, CalendarHistory history) {
        this.client = client;
        this.book = book;
        this.history = history;
    }

    /** Also gives this read to the {@link CalendarBook} and the {@link CalendarHistory}: one request, three uses. */

    @Override
    public List<EconomicEvent> economicEvents(Instant from, Instant to) {
        try {
            validateWindow(from, to);
            XoomarCalendarResponse response = client.get()
                    .uri(uriBuilder -> uriBuilder.path("/api/markets/calendar")
                            .queryParam("from", from.atOffset(ZoneOffset.UTC).toLocalDate())
                            .queryParam("to", to.atOffset(ZoneOffset.UTC).toLocalDate())
                            .build())
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (request, responseMessage) -> {
                        throw new XoomarEconomicCalendarSourceException(
                                "XOOMAR economic calendar returned " + responseMessage.getStatusCode(), null);
                    })
                    .body(XoomarCalendarResponse.class);
            if (response == null || response.data() == null) {
                return List.of();
            }
            Instant fetchedAt = Instant.now();
            Instant sourceUpdatedAt = parseInstant(response.updatedAt());
            book.publish(new CalendarRead(SOURCE_NAME, fetchedAt, from, to, Set.of("US"), coveredCurrencies(),
                    response.data().stream().filter(event -> event != null && hasText(event.eventName()))
                            .map(XoomarEconomicCalendarSource::toAnnouncement).filter(Objects::nonNull).toList()));
            keep(response.data(), fetchedAt);
            return response.data().stream()
                    .filter(event -> event != null && hasText(event.eventName()))
                    .map(event -> toDomain(event, sourceUpdatedAt, fetchedAt))
                    .filter(Objects::nonNull)
                    .toList();
        } catch (IllegalArgumentException | XoomarEconomicCalendarSourceException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new XoomarEconomicCalendarSourceException(
                    "Unable to retrieve the XOOMAR economic calendar", exception);
        }
    }

    private EconomicEvent toDomain(XoomarCalendarEvent event,
                                   Instant sourceUpdatedAt,
                                   Instant fetchedAt) {
        Instant scheduledAt = parseInstant(event.scheduledAt());
        if (scheduledAt == null) {
            return null;
        }
        return new EconomicEvent(
                null,
                SOURCE_NAME,
                event.source(),
                event.sourceEventId(),
                event.eventName(),
                firstText(event.sector(), event.type()),
                scheduledAt,
                null,
                currencies(event),
                List.of(),
                mapImpact(event.importance()),
                value(event.actual()) == null ? EconomicEventStatus.SCHEDULED : EconomicEventStatus.RELEASED,
                value(event.previous()),
                value(event.forecast()),
                value(event.actual()),
                event.unit(),
                sourceUpdatedAt,
                fetchedAt,
                NORMALIZATION_VERSION);
    }

    private static CalendarAnnouncement toAnnouncement(XoomarCalendarEvent event) {
        Instant scheduledAt = parseInstant(event.scheduledAt());
        if (scheduledAt == null) {
            return null;
        }
        OffsetDateTime time = scheduledAt.atOffset(ZoneOffset.UTC);
        boolean dayOnly = isDayOnly(scheduledAt);
        return new CalendarAnnouncement(SOURCE_NAME, event.eventName(), event.source(), event.countryCode(),
                event.periodLabel(), time.toLocalDate(), dayOnly ? null : scheduledAt, mapImpact(event.importance()),
                currencies(event), value(event.previous()), value(event.forecast()), value(event.actual()),
                event.unit());
    }

    /** The history never makes the calendar read fail. */
    private void keep(List<XoomarCalendarEvent> events, Instant readAt) {
        try {
            history.save(events.stream().filter(event -> event != null && hasText(event.eventName()))
                    .map(XoomarEconomicCalendarSource::toState).filter(Objects::nonNull).toList(), readAt, false);
        } catch (RuntimeException exception) {
            log.warn("XOOMAR calendar history not recorded errorType={} message={}",
                    exception.getClass().getSimpleName(), exception.getMessage());
        }
    }

    private static AnnouncementState toState(XoomarCalendarEvent event) {
        Instant scheduledAt = parseInstant(event.scheduledAt());
        if (scheduledAt == null) {
            return null;
        }
        return new AnnouncementState(SOURCE_NAME, event.sourceEventId(), event.eventId(), event.eventName(),
                event.source(), event.countryCode(), currencies(event), event.periodLabel(), scheduledAt,
                isDayOnly(scheduledAt) ? TimePrecision.DAY : TimePrecision.EXACT, mapImpact(event.importance()),
                value(event.previous()), null, value(event.forecast()), value(event.actual()), event.unit(), null);
    }

    /** A date without an hour is read as midnight UTC, and no covered agency publishes at that time. */
    private static boolean isDayOnly(Instant scheduledAt) {
        return scheduledAt.atOffset(ZoneOffset.UTC).toLocalTime().equals(LocalTime.MIDNIGHT);
    }

    @Override
    public Set<String> coveredCurrencies() {
        return Set.of(US_CURRENCY);
    }

    /** A release without a currency gets one only when its agency is a known US agency. */
    private static List<String> currencies(XoomarCalendarEvent event) {
        if (hasText(event.currency())) {
            return List.of(event.currency());
        }
        return event.source() != null && US_AGENCIES.contains(event.source().trim().toLowerCase(Locale.ROOT))
                ? List.of(US_CURRENCY) : List.of();
    }

    private static ImpactLevel mapImpact(String value) {
        if (value == null) {
            return ImpactLevel.UNKNOWN;
        }
        return switch (value.toLowerCase()) {
            case "low" -> ImpactLevel.LOW;
            case "medium", "med" -> ImpactLevel.MEDIUM;
            case "high" -> ImpactLevel.HIGH;
            default -> ImpactLevel.UNKNOWN;
        };
    }

    private static String value(JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        return value.isTextual() ? value.textValue() : value.toString();
    }

    private static Instant parseInstant(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (Exception ignored) {
            try {
                return OffsetDateTime.parse(value).toInstant();
            } catch (Exception ignoredOffset) {
                try {
                    return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
                } catch (Exception ignoredLocal) {
                    try {
                        return LocalDate.parse(value).atStartOfDay().toInstant(ZoneOffset.UTC);
                    } catch (Exception ignoredDate) {
                        return null;
                    }
                }
            }
        }
    }

    private static String firstText(String first, String second) {
        return hasText(first) ? first : second;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private static void validateWindow(Instant from, Instant to) {
        if (from == null || to == null || from.isAfter(to)
                || from.plusSeconds(31L * 86400L).isBefore(to)) {
            throw new IllegalArgumentException("XOOMAR calendar window must be between 0 and 31 days");
        }
    }

    public record XoomarCalendarResponse(
            List<XoomarCalendarEvent> data,
            String updatedAt
    ) {
    }

    public record XoomarCalendarEvent(
            String id,
            String eventId,
            String eventName,
            String source,
            String countryCode,
            String currency,
            String importance,
            String type,
            String sector,
            String scheduledAt,
            String periodLabel,
            String unit,
            JsonNode previous,
            JsonNode forecast,
            JsonNode actual
    ) {
        String sourceEventId() {
            if (hasText(id)) {
                return id;
            }
            if (hasText(eventId)) {
                return eventId;
            }
            return fallbackSourceEventId();
        }

        private String fallbackSourceEventId() {
            String identity = encode(source)
                    + encode(countryCode)
                    + encode(currency)
                    + encode(eventName)
                    + encode(scheduledAt)
                    + encode(periodLabel);
            return "fallback:" + sha256(identity);
        }

        private static String encode(String value) {
            String normalized = value == null ? "" : value;
            return normalized.length() + ":" + normalized;
        }

        private static String sha256(String value) {
            try {
                byte[] digest = MessageDigest.getInstance("SHA-256")
                        .digest(value.getBytes(StandardCharsets.UTF_8));
                StringBuilder result = new StringBuilder(digest.length * 2);
                for (byte part : digest) {
                    result.append(String.format("%02x", part));
                }
                return result.toString();
            } catch (NoSuchAlgorithmException exception) {
                throw new IllegalStateException("SHA-256 is not available", exception);
            }
        }
    }
}
