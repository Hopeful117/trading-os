/** Several markets compared by Market Intelligence (Story 0276). No score and no advice. */
export interface MarketComparison {
  comparedAt: string;
  withSituation: ComparedMarket[];
  withoutSituation: ComparedMarket[];
  notRead: { marketId: string; reason: string }[];
}

export interface ComparedMarket {
  marketId: string;
  provider: string;
  symbol: string;
  price: { value: number; source: string; ageSeconds: number };
  trends: { interval: string; direction: string; phase: string | null }[];
  situations: MarketSituation[];
  warnings: MarketWarning[];
}

/** The distance is positive when the level is above the price. */
export interface MarketSituation {
  type: string;
  intervals: string[];
  direction: string | null;
  level: {
    price: number;
    type: 'HIGH' | 'LOW';
    at: string;
    distance: number;
    distanceInAtr: number | null;
  } | null;
}

/** Without an interval, the warning is about the timeframes together. */
export interface MarketWarning {
  type: string;
  interval: string | null;
}

/** Which currency leads, and which markets move together (Story 0281). */
export interface MarketLinks {
  calculatedAt: string;
  rules: { linkedFrom: number; linkDays: number; minimumCurrencies: number };
  currencies: {
    problem: string | null;
    until: string | null;
    marketsLeftOut: { market: string; reason: string }[];
    periods: {
      days: number;
      sinceCloseOf: string;
      currencies: { currency: string; changePercent: number }[];
    }[];
  };
  links: MarketLink[];
  notCalculated: { first: string; second: string; commonDays: number; reason: string }[];
  notRead: { marketId: string; symbol: string | null; reason: string }[];
}

/** From −1, opposite moves, to 1, moves together. */
export interface MarketLink {
  first: string;
  second: string;
  value: number;
  days: number;
  linked: boolean;
}
