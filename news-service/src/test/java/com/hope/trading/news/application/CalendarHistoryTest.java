package com.hope.trading.news.application;

import com.hope.trading.news.domain.AnnouncementState;
import com.hope.trading.news.domain.AnnouncementState.TimePrecision;
import com.hope.trading.news.domain.ImpactLevel;
import com.hope.trading.news.persistence.AnnouncementStateEntity;
import com.hope.trading.news.persistence.AnnouncementStateRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED;

@DataJpaTest(properties = {
        "spring.flyway.enabled=false",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.database-platform=org.hibernate.dialect.H2Dialect"
})
@Import(CalendarHistory.class)
@Transactional(propagation = NOT_SUPPORTED)
class CalendarHistoryTest {
    private static final Instant FIRST = Instant.parse("2027-02-01T09:00:00Z");

    @Autowired
    CalendarHistory history;
    @Autowired
    AnnouncementStateRepository rows;

    @AfterEach
    void empty() {
        rows.deleteAll();
    }

    @Test
    void movesOnlyTheLastReadOfAnUnchangedContent() {
        read(0, state("a", "2.0", null));
        read(1, state("a", "2.0", null));

        assertThat(stored()).extracting(AnnouncementStateEntity::firstReadAt, AnnouncementStateEntity::lastReadAt)
                .containsExactly(tuple(at(0), at(1)));
        assertThat(stored().getFirst().state()).isEqualTo(state("a", "2.0", null));
    }

    @Test
    void keepsEveryContentIncludingOneThatComesBack() {
        read(0, state("a", "2.0", null));
        read(1, state("a", "2.1", null));
        read(2, state("a", "2.0", null));
        read(3, state("a", "2.0", "2.2"));

        assertThat(stored()).extracting(row -> row.state().forecastValue() + " " + row.state().actualValue())
                .containsExactly("2.0 null", "2.1 null", "2.0 null", "2.0 2.2");
    }

    @Test
    void doesNotGrowWithTwoAnnouncementsUnderOneIdentifier() {
        for (int minute = 0; minute < 3; minute++) {
            read(minute, state("a", "2.0", null), state("a", "3.0", null));
        }

        assertThat(stored()).hasSize(2).allSatisfy(row -> assertThat(row.lastReadAt()).isEqualTo(at(2)));
    }

    @Test
    void marksATakeoverAndContinuesItsRows() {
        assertThat(history.hasTakeover("biquote")).isFalse();
        history.save(List.of(state("a", "2.0", null)), at(0), true);
        read(1, state("a", "2.0", null));

        assertThat(history.hasTakeover("biquote")).isTrue();
        assertThat(history.hasTakeover("xoomar")).isFalse();
        assertThat(stored()).singleElement().satisfies(row -> {
            assertThat(row.reconstructed()).isTrue();
            assertThat(row.lastReadAt()).isEqualTo(at(1));
        });
    }

    private void read(int minute, AnnouncementState... states) {
        history.save(List.of(states), at(minute), false);
    }

    private static Instant at(int minute) {
        return FIRST.plusSeconds(minute * 60L);
    }

    private List<AnnouncementStateEntity> stored() {
        return rows.findAll().stream()
                .sorted(Comparator.comparing(AnnouncementStateEntity::firstReadAt)).toList();
    }

    private static AnnouncementState state(String id, String forecast, String actual) {
        return new AnnouncementState("biquote", id, "series", "CPI", null, "US", List.of("USD"), null,
                Instant.parse("2027-02-10T13:30:00Z"), TimePrecision.EXACT, ImpactLevel.HIGH, "1.9", null,
                forecast, actual, "percent", "none");
    }
}
