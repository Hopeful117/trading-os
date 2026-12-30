package com.hope.trading.market_intelligence.application.ideas;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface CheckedIdeaStore {
    void add(CheckedIdea idea);

    /** False when this rule already had an idea on this market for this candle. */
    boolean propose(CheckedIdea idea);

    /** The ideas of the rule on this market without a result, from the oldest. */
    List<CheckedIdea> openProposals(String rule, UUID marketId);

    /** All the ideas of the rule, from the oldest to the newest. */
    List<CheckedIdea> proposals(String rule);

    /** The ideas without a result that ended at this time or before, from the oldest. */
    List<CheckedIdea> waiting(Instant endedBy, int limit);

    /** Does nothing when the idea already has a result. */
    void finish(UUID ideaId, CheckedIdea.Result result, Instant measuredAt);

    /** From the oldest to the newest. */
    List<CheckedIdea> of(UUID ownerId, Instant since);

    /** Only the ideas of this trader and those of Market Intelligence. */
    List<CheckedIdea> find(UUID ownerId, Collection<UUID> ideaIds);
}
