import { HttpErrorResponse } from '@angular/common/http';
import { RiskReason } from '../models/trade-plan.model';
import { refusalMessage } from './service-refusal';

export interface TradePreparationFailure {
  code: string;
  message: string;
  retryable: boolean;
  reasons: RiskReason[];
  warnings: RiskReason[];
  metrics: Record<string, number>;
}

export function tradePreparationFailure(error: unknown): TradePreparationFailure | null {
  if (!(error instanceof HttpErrorResponse) || typeof error.error?.code !== 'string') {
    return null;
  }
  const body = error.error as Partial<TradePreparationFailure>;
  if (body.code !== 'RISK_PREFLIGHT_REJECTED' && body.code !== 'RISK_PREFLIGHT_UNAVAILABLE') {
    return null;
  }
  return {
    code: body.code,
    message: refusalMessage(error, 'Le contrôle du risque a échoué.'),
    retryable: body.retryable !== false,
    reasons: Array.isArray(body.reasons) ? body.reasons : [],
    warnings: Array.isArray(body.warnings) ? body.warnings : [],
    metrics: body.metrics && typeof body.metrics === 'object' ? body.metrics : {},
  };
}

/** Why the account facts could not be refreshed. The step that needed them was not started. */
export function accountRefreshErrorMessage(error: unknown): string {
  return `Les données du compte sont trop anciennes. ${refusalMessage(
    error,
    'Elles n’ont pas pu être actualisées auprès du broker. Réessayez dans deux minutes.',
  )}`;
}
