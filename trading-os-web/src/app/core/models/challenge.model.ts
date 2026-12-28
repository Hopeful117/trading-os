import { HttpErrorResponse } from '@angular/common/http';

export type ChallengeStatus = 'ACTIVE' | 'PASSED' | 'BREACHED';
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
}

export interface StartChallengeRequest {
  definitionId: string;
  definitionVersion: string;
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
