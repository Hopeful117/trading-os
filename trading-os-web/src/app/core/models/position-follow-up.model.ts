import { ComingAnnouncements } from './economic-calendar.model';
import { ReadingLevel, ReadingStatus } from './market-reading.model';

/** The distance is absent without a price, or when the price has passed the value. */
export interface FollowedProtection {
  status: 'SET' | 'MISSING' | 'UNKNOWN' | 'PASSED';
  price: number | null;
  distance: number | null;
  atOrBeyondEntry: boolean | null;
}

export interface FollowedTimeframe {
  interval: string;
  status: ReadingStatus;
  trend: string;
  atr: number | null;
  moveSinceEntryInAtr: number | null;
  stopDistanceInAtr: number | null;
  targetDistanceInAtr: number | null;
  levelsBeforeStop: ReadingLevel[];
  levelsBeforeTarget: ReadingLevel[];
}

export interface FollowedReference {
  type: string;
  price: number;
  distance: number;
}

/** Without a price, the reason says why. */
export interface FollowedPosition {
  positionId: string;
  symbol: string;
  direction: 'LONG' | 'SHORT' | null;
  reason: string | null;
  closePrice: { price: number; source: string; observedAt: string; ageSeconds: number } | null;
  moveSinceEntry: number | null;
  stopLoss: FollowedProtection;
  target: FollowedProtection;
  remainingRewardRisk: number | null;
  timeframes: FollowedTimeframe[];
  dayAndWeek: {
    status: ReadingStatus;
    beforeStop: FollowedReference[];
    beforeTarget: FollowedReference[];
  } | null;
}

/** One position compared with its market by Trading Core (Stories 0283 and 0284). */
export interface PositionFollowUp {
  positionsObservedAt: string;
  positions: FollowedPosition[];
  announcements: ComingAnnouncements;
}
