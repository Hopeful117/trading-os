package com.hope.trading.market_intelligence.application.ideas;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public interface CheckedIdeaStore {
    void add(CheckedIdea idea);

    /** The ideas without a result that ended at this time or before, from the oldest. */
    List<CheckedIdea> waiting(Instant endedBy, int limit);

    /** Does nothing when the idea already has a result. */
    void finish(UUID ideaId, CheckedIdea.Result result, Instant measuredAt);

    /** From the oldest to the newest. */
    List<CheckedIdea> of(UUID ownerId, Instant since);
}
