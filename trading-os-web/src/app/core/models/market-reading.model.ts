export type ReadingStatus =
  'AVAILABLE' | 'STALE' | 'INSUFFICIENT_HISTORY' | 'MISSING' | 'UNAVAILABLE';

/** Distances are positive when the level is above the reference price. */
export interface ReadingLevel {
  type: 'HIGH' | 'LOW';
  price: number;
  at: string;
  protectedLevel: boolean;
  distance: number;
  distanceInAtr: number | null;
}

/** Without candles, only the interval and the status are present. */
export interface ReadingTimeframe {
  interval: string;
  status: ReadingStatus;
  lastCandleClose: string | null;
  direction: string | null;
  phase: string | null;
  atr: { value: number; ratioToUsual: number; abnormal: boolean } | null;
  levelsAbove: ReadingLevel[];
  levelsBelow: ReadingLevel[];
  fartherLevelsNotShown: number;
}

export interface ReadingPeriod {
  high: number;
  low: number;
  highDistance: number;
  lowDistance: number;
}

/** Facts calculated by Market Intelligence from the past prices of one market (Story 0274). */
export interface MarketReading {
  marketId: string;
  symbol: string;
  readAt: string;
  referencePrice: { price: number; source: string; observedAt: string; ageSeconds: number };
  timeframes: ReadingTimeframe[];
  dayAndWeek: {
    status: ReadingStatus;
    previousDay: ReadingPeriod | null;
    previousWeek: ReadingPeriod | null;
    usualDailyRange: number | null;
    usualRangeUsedPercent: number | null;
  } | null;
}
