/** What the market watch kept (Story 0280). Facts only. */
export interface MarketWatch {
  until: string;
  newSituations: WatchedSituation[];
  olderNewSituationsLeftOut: number;
  alreadyPresent: WatchedSituation[];
}

/** Without absentAt, it was there at the first reading. Without endedAt, it was there at the last one. */
export interface WatchedSituation {
  symbol: string;
  type: string;
  intervals: string[];
  direction: string | null;
  levelPrice: number | null;
  levelType: 'HIGH' | 'LOW' | null;
  levelAt: string | null;
  absentAt: string | null;
  appearedAt: string;
  lastSeenAt: string;
  endedAt: string | null;
}
