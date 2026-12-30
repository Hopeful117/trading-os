import { providerText } from '../utils/reading-text';

export type MarketProductType = 'SPOT' | 'LINEAR_PERPETUAL' | 'CFD';

export interface MarketResponse {
  marketId: string;

  provider: string;

  symbol: string;

  providerSymbol?: string | null;

  baseAsset: string;

  quoteAsset: string;

  productType?: MarketProductType | null;

  identityResolved?: boolean;

  /** Only a market with a complete contract can receive an order. */
  contractMultiplier?: number | null;
  contractSourceId?: string | null;
  contractSourceVersion?: number | null;
  contractObservedAt?: string | null;

  marketState: {
    tradingStatus: string;
    tradable: boolean;
    closureReason: string;
    lastUpdated: string;
  };

  marketConstraints: {
    minimumOrderSize: number;
    minimumCost: number;
    tickSize: number;
    quantityPrecision: number;
    pricePrecision: number;
  };
}

/** The same rule as Trading Core, which refuses an order on a cTrader CFD without its complete contract. */
export function canReceiveOrder(market: MarketResponse): boolean {
  return (
    market.provider === 'CTRADER' &&
    market.productType === 'CFD' &&
    [
      market.contractMultiplier,
      market.contractSourceId,
      market.contractSourceVersion,
      market.contractObservedAt,
    ].every((value) => value !== null && value !== undefined)
  );
}

/** Two markets can have the same symbol and the same provider: the product separates them. */
export function marketOriginText(market: MarketResponse): string {
  const provider = providerText(market.provider);
  return market.productType
    ? `${provider}, ${marketProductTypeLabel(market.productType)}`
    : provider;
}

export function marketProductTypeLabel(productType: MarketProductType | null | undefined): string {
  switch (productType) {
    case 'SPOT':
      return 'Spot';
    case 'LINEAR_PERPETUAL':
      return 'Futures';
    case 'CFD':
      return 'CFD';
    default:
      return 'Unknown';
  }
}
