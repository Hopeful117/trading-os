import { HttpErrorResponse } from '@angular/common/http';

export type ChallengeStatus = 'ACTIVE' | 'PASSED' | 'BREACHED' | 'ENDED';
export type ProgressionValueSource = 'BALANCE' | 'EQUITY';
export type SettlementModel = 'CASH' | 'INVENTORY';
export type InstrumentProductType = 'SPOT' | 'LINEAR_PERPETUAL' | 'INVERSE_PERPETUAL';

export interface ChallengeDefinition {
  id: string;
  definitionVersion: string;
  provider: string;
  product: string;
  planCode: string;
  capitalCurrency: string;
  startingCapital: number;
  profitTargetRatio: number;
  progressionValueSource: ProgressionValueSource;
  requiredSettlementModel: SettlementModel | null;
  requiredInstrumentProductType: InstrumentProductType | null;
  riskPolicyId: string;
  riskPolicyVersion: string;
  sourceUrl: string;
  retrievedAt: string;
  effectiveFrom: string;
  provenance: string;
  durationDays?: number | null;
  evaluationStartRequired?: boolean;
}

export interface StartChallengeRequest {
  definitionId: string;
  definitionVersion: string;
  /** Day on which the provider started the evaluation, as yyyy-mm-dd. */
  evaluationStartedOn?: string;
}

export interface ChallengeInstance {
  id: string;
  accountId: string;
  definitionId: string;
  definitionVersion: string;
  riskPolicyId: string;
  riskPolicyVersion: string;
  startingCapital: number;
  capitalCurrency: string;
  startedAt: string;
  status: ChallengeStatus;
  passedAt: string | null;
  breachedAt: string | null;
  terminalReason: string | null;
  terminalRiskEvaluationId: string | null;
}

export interface ChallengeProgress {
  challengeId: string;
  accountId: string;
  definitionId: string;
  definitionVersion: string;
  status: ChallengeStatus;
  startingCapital: number;
  currentValue: number | null;
  targetValue: number;
  currentProfit: number | null;
  targetProgress: number | null;
  dailyReferenceBalance: number | null;
  dailyLossRemaining: number | null;
  totalDrawdownRemaining: number | null;
  evaluatedAt: string | null;
  passedAt: string | null;
  breachedAt: string | null;
  terminalReason: string | null;
  terminalRiskEvaluationId: string | null;
  followUp?: ChallengeFollowUp;
}

/** Facts to compare with the provider. An unknown fact is null, never zero. */
export interface ChallengeFollowUp {
  phaseKey: string | null;
  dailyEquityFloor: number | null;
  totalEquityFloor: number | null;
  tradingDays: number | null;
  minimumTradingDays: number | null;
  evaluationStartedOn: string | null;
  endsOn: string | null;
  daysRemaining: number | null;
  endedAt: string | null;
  brokerAccount: boolean;
  accountReadAt: string | null;
  accountReadingOld: boolean;
  /** Equity behind the margins when Trading OS estimated it because a position is open. */
  estimatedEquity?: number | null;
  /** The account was read again since the margins were calculated. */
  marginsOutdated?: boolean;
}

export interface ChallengeProblemDetail {
  code?: string;
  detail?: string;
  title?: string;
  status?: number;
}

export function challengeErrorCode(error: unknown): string | null {
  if (!(error instanceof HttpErrorResponse) || typeof error.error?.code !== 'string') {
    return null;
  }
  return error.error.code;
}
