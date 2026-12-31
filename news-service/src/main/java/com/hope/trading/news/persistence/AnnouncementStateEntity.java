package com.hope.trading.news.persistence;

import com.hope.trading.news.domain.AnnouncementState;
import com.hope.trading.news.domain.AnnouncementState.TimePrecision;
import com.hope.trading.news.domain.ImpactLevel;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** One content of an announcement. Only {@code lastReadAt} changes after the row is written. */
@Entity
@Table(name = "economic_calendar_states")
public class AnnouncementStateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    UUID id;
    @Column(name = "source_name", nullable = false, length = 100, updatable = false)
    String sourceName;
    @Column(name = "external_id", nullable = false, columnDefinition = "TEXT", updatable = false)
    String externalId;
    @Column(name = "series_id", columnDefinition = "TEXT", updatable = false)
    String seriesId;
    @Column(nullable = false, columnDefinition = "TEXT", updatable = false)
    String name;
    @Column(columnDefinition = "TEXT", updatable = false)
    String agency;
    @Column(columnDefinition = "TEXT", updatable = false)
    String country;
    @Column(columnDefinition = "TEXT", updatable = false)
    String currencies;
    @Column(columnDefinition = "TEXT", updatable = false)
    String period;
    @Column(name = "scheduled_at", nullable = false, updatable = false)
    Instant scheduledAt;
    @Column(name = "time_precision", nullable = false, length = 20, updatable = false)
    @Enumerated(EnumType.STRING)
    TimePrecision timePrecision;
    @Column(nullable = false, length = 20, updatable = false)
    @Enumerated(EnumType.STRING)
    ImpactLevel importance;
    @Column(name = "previous_value", columnDefinition = "TEXT", updatable = false)
    String previousValue;
    @Column(name = "revised_previous_value", columnDefinition = "TEXT", updatable = false)
    String revisedPreviousValue;
    @Column(name = "forecast_value", columnDefinition = "TEXT", updatable = false)
    String forecastValue;
    @Column(name = "actual_value", columnDefinition = "TEXT", updatable = false)
    String actualValue;
    @Column(columnDefinition = "TEXT", updatable = false)
    String unit;
    @Column(columnDefinition = "TEXT", updatable = false)
    String multiplier;
    @Column(nullable = false, updatable = false)
    boolean reconstructed;
    @Column(name = "first_read_at", nullable = false, updatable = false)
    Instant firstReadAt;
    @Column(name = "last_read_at", nullable = false)
    Instant lastReadAt;

    protected AnnouncementStateEntity() { }

    public static AnnouncementStateEntity firstRead(AnnouncementState state, Instant readAt, boolean reconstructed) {
        AnnouncementStateEntity entity = new AnnouncementStateEntity();
        entity.sourceName = state.source();
        entity.externalId = state.externalId();
        entity.seriesId = state.seriesId();
        entity.name = state.name();
        entity.agency = state.agency();
        entity.country = state.country();
        entity.currencies = String.join(",", state.currencies());
        entity.period = state.period();
        entity.scheduledAt = state.scheduledAt();
        entity.timePrecision = state.timePrecision();
        entity.importance = state.importance();
        entity.previousValue = state.previousValue();
        entity.revisedPreviousValue = state.revisedPreviousValue();
        entity.forecastValue = state.forecastValue();
        entity.actualValue = state.actualValue();
        entity.unit = state.unit();
        entity.multiplier = state.multiplier();
        entity.reconstructed = reconstructed;
        entity.firstReadAt = readAt;
        entity.lastReadAt = readAt;
        return entity;
    }

    public AnnouncementState state() {
        List<String> codes = currencies == null || currencies.isBlank()
                ? List.of() : Arrays.asList(currencies.split(","));
        return new AnnouncementState(sourceName, externalId, seriesId, name, agency, country, codes, period,
                scheduledAt, timePrecision, importance, previousValue, revisedPreviousValue, forecastValue,
                actualValue, unit, multiplier);
    }

    public void readAgain(Instant readAt) {
        lastReadAt = readAt;
    }

    public String externalId() {
        return externalId;
    }

    public Instant firstReadAt() {
        return firstReadAt;
    }

    public Instant lastReadAt() {
        return lastReadAt;
    }

    public boolean reconstructed() {
        return reconstructed;
    }
}
