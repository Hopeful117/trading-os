export interface IdeaResult {
  outcome: string;
  reason: string | null;
  r: number | null;
  closedAt: string | null;
}

/** The average is absent when too few ideas are finished. */
export interface IdeaSummary {
  origin: string;
  revised: number;
  waiting: number;
  finished: number;
  stops: number;
  firstTargets: number;
  closedAfterTime: number;
  entryNotReached: number;
  notMeasurable: number;
  averageR: number | null;
}

/** How the results are measured. */
export interface IdeaMeasure {
  longestLifeHours: number;
  revisedWithinMinutes: number;
  finishedIdeasForAnAverage: number;
  commissionsIncluded: boolean;
}

export interface ProposedIdea {
  ideaId: string;
  marketId: string;
  symbol: string;
  proposedAt: string;
  endsAt: string;
  direction: string;
  entryPrice: number;
  stopLoss: number;
  target: number;
  /** A missing key was not read. */
  context: Record<string, number>;
  result: IdeaResult | null;
}

/** The two closes that would give an idea, for the candle that ends at candleClosesAt. */
export interface AnnouncedLevels {
  candleClosesAt: string;
  buyAbove: number;
  sellBelow: number;
}

export interface IdeaLook {
  symbol: string;
  marketId: string | null;
  lookedAt: string | null;
  answer: string;
  next: AnnouncedLevels | null;
}

export interface IdeaRule {
  name: string;
  proof: string;
  stopInAtr: number;
  targetInR: number;
  pastTest: {
    from: string;
    to: string;
    trades: number;
    averageR: number;
    lowR: number;
    highR: number;
    gainsOutOf100: number;
  };
  real: IdeaSummary;
  lastLooks: IdeaLook[];
  open: ProposedIdea[];
  finished: ProposedIdea[];
  olderIdeasLeftOut: number;
}

export interface ProposedIdeas {
  readAt: string;
  rules: IdeaRule[];
  measuredWith: IdeaMeasure;
}

export interface CheckedIdea {
  ideaId: string;
  origin: string;
  symbol: string;
  checkedAt: string;
  endsAt: string;
  direction: string;
  entryPrice: number;
  stopLoss: number;
  targets: number[];
  revised: boolean;
  result: IdeaResult | null;
}

export interface CheckedIdeas {
  since: string;
  rules: IdeaMeasure;
  byOrigin: IdeaSummary[];
  ideas: CheckedIdea[];
  olderIdeasLeftOut: number;
}

export interface RangeForecast {
  marketId: string;
  symbol: string;
  startsAt: string;
  endsAt: string;
  levels: { timesOutOf100: number; range: number; inAtr: number; usualRange: number }[];
  medianAgainstUsualPercent: number;
  announcements: {
    status: 'ANNOUNCEMENT' | 'NONE_KNOWN' | 'UNKNOWN';
    announcements: { title: string; scheduledAt: string | null }[];
    otherHighImportance: { title: string; scheduledAt: string | null }[];
    measured: {
      timesOutOf100: number;
      withAnnouncement: { from: string; to: string; seenOutOf100: number }[];
    } | null;
  };
  trackRecord: {
    status: string;
    verified: number;
    neededToConclude: number;
    seen: { timesOutOf100: number; seenOutOf100: number }[];
    byAnnouncement: {
      status: string;
      verified: number;
      seen: { timesOutOf100: number; seenOutOf100: number }[];
    }[];
  };
}
