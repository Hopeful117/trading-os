import { MarketProductType } from './market-response';

export interface WatchedMarket {
  symbol: string;
  /** Null until a reading has found the market. */
  marketId: string | null;
  addedAt: string;
  lastReadingAt: string | null;
  lastProblem: string | null;
  lastFullReadingAt: string | null;
}

export interface WatchedMarketList {
  provider: string;
  maximum: number;
  readingEveryMinutes: number;
  /** The only markets on which Trading OS looks for its own ideas. */
  ideaMarkets: string[];
  markets: WatchedMarket[];
}

/** A market of the cTrader account that Trading OS does not read yet. */
export interface AccountMarket {
  providerName: string;
  symbol: string;
  description: string | null;
}

/** The product types that the trader can confirm for a cTrader market. */
export type ConfirmedProductType = Extract<MarketProductType, 'CFD' | 'SPOT'>;
