export type CostsProblem = 'DEALS_MISSING' | 'CONVERSION_FEE_UNKNOWN';
export type RiskProblem = 'NO_PLAN' | 'SEVERAL_ORDERS' | 'PLANNED_RISK_MISSING';
export type IdeaFate = 'NO_PLAN' | 'PLAN_WITHOUT_ORDER' | 'ORDER_WITHOUT_TRADE';

/** The result is in R: 1 R is the amount risked. Without an outcome, the idea is still waiting. */
export interface ReviewedIdea {
  ideaId: string;
  origin: string;
  symbol: string;
  direction: string;
  checkedAt: string;
  entryPrice: number;
  stopLoss: number;
  firstTarget: number;
  outcome: string | null;
  reason: string | null;
  r: number | null;
}

/** In R, from the idea to the trade. The three parts add up to the total. */
export interface IdeaDifference {
  total: number;
  entryPrice: number;
  costs: number;
  rest: number;
}

/** The fee is a positive cost. The swap is negative when it costs money. */
export interface ReviewedTrade {
  tradeId: string;
  symbol: string;
  direction: string;
  quantity: number;
  openedAt: string | null;
  closedAt: string;
  entryPrice: number | null;
  exitPrice: number | null;
  grossResult: number | null;
  fee: number | null;
  swap: number | null;
  netResult: number | null;
  costsProblem: CostsProblem | null;
  planId: string | null;
  planVersion: number | null;
  plannedRisk: number | null;
  resultInR: number | null;
  riskProblem: RiskProblem | null;
  ideaId: string | null;
  idea: ReviewedIdea | null;
  difference: IdeaDifference | null;
}

export interface IdeaWithoutTrade {
  idea: ReviewedIdea;
  fate: IdeaFate;
  planId: string | null;
  planVersion: number | null;
}

export interface TradeReview {
  from: string;
  until: string;
  currency: string;
  executionMode: 'LIVE' | 'PAPER' | null;
  totals: {
    trades: number;
    withNetResult: number;
    netResult: number | null;
    withResultInR: number;
    resultInR: number | null;
    averageInR: number | null;
    tradesForAnAverage: number;
  };
  trades: ReviewedTrade[];
  ideasRead: boolean;
  ideasWithoutTrade: IdeaWithoutTrade[];
}
