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
