package com.hope.trading.news.application;

import com.hope.trading.news.domain.AnnouncementState;
import com.hope.trading.news.persistence.AnnouncementStateEntity;
import com.hope.trading.news.persistence.AnnouncementStateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Keeps every content read for an announcement, with its first and last read dates (Story 0318). Nothing is
 * overwritten and nothing is deleted. It is separate from the calendar reads, which do not use it.
 */
@Service
public class CalendarHistory {
    private final AnnouncementStateRepository states;

    public CalendarHistory(AnnouncementStateRepository states) {
        this.states = states;
    }

    /**
     * Records one read, in its own transaction: a failure here never cancels the work of the caller.
     * {@code reconstructed} marks a takeover of past announcements, which is not point-in-time.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void save(List<AnnouncementState> read, Instant readAt, boolean reconstructed) {
        Instant at = readAt.truncatedTo(ChronoUnit.SECONDS);
        read.stream().distinct()
                .collect(Collectors.groupingBy(AnnouncementState::source))
                .forEach((source, ofSource) -> save(source, ofSource, at, reconstructed));
    }

    @Transactional(readOnly = true)
    public boolean hasTakeover(String source) {
        return states.existsBySourceNameAndReconstructedTrue(source);
    }

    private void save(String source, List<AnnouncementState> read, Instant at, boolean reconstructed) {
        Map<String, List<AnnouncementStateEntity>> known = states.findBySourceNameAndExternalIdIn(source,
                        read.stream().map(AnnouncementState::externalId).distinct().toList()).stream()
                .collect(Collectors.groupingBy(AnnouncementStateEntity::externalId));
        // The latest read of each announcement, taken before any row moves. Only its rows can continue: a value
        // that comes back is a new row. There are several when a source gives two announcements one identifier.
        Map<String, Instant> latest = new HashMap<>();
        known.forEach((id, rows) -> latest.put(id,
                rows.stream().map(AnnouncementStateEntity::lastReadAt).max(Instant::compareTo).orElseThrow()));
        Map<String, List<AnnouncementStateEntity>> open = new HashMap<>();
        known.forEach((id, rows) -> open.put(id,
                rows.stream().filter(row -> row.lastReadAt().equals(latest.get(id))).toList()));
        List<AnnouncementStateEntity> added = new ArrayList<>();
        for (AnnouncementState state : read) {
            open.getOrDefault(state.externalId(), List.of()).stream()
                    .filter(row -> row.state().equals(state))
                    .findFirst()
                    .ifPresentOrElse(row -> row.readAgain(at),
                            () -> added.add(AnnouncementStateEntity.firstRead(state, at, reconstructed)));
        }
        states.saveAll(added);
    }
}
