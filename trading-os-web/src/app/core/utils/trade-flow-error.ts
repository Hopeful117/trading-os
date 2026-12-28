import { HttpErrorResponse } from '@angular/common/http';
import { RiskReason } from '../models/trade-plan.model';
import { serviceRefusal } from './service-refusal';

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
    message: typeof body.message === 'string' ? body.message : 'Le contrôle du risque a échoué.',
    retryable: body.retryable !== false,
    reasons: Array.isArray(body.reasons) ? body.reasons : [],
    warnings: Array.isArray(body.warnings) ? body.warnings : [],
    metrics: body.metrics && typeof body.metrics === 'object' ? body.metrics : {},
  };
}

/** Why the account facts could not be refreshed. The step that needed them was not started. */
export function accountRefreshErrorMessage(error: unknown): string {
  const code = error instanceof HttpErrorResponse ? error.error?.code : null;
  switch (code) {
    case 'BROKER_AUTHORIZATION_REQUIRED':
      return 'Les données du compte sont trop anciennes et l’autorisation cTrader a expiré. Reconnectez le compte sur la page Comptes.';
    case 'BROKER_SNAPSHOT_DEFERRED':
      return 'Les données du compte sont trop anciennes. Une synchronisation est en cours ou date de moins de deux minutes. Réessayez dans deux minutes.';
    case 'BROKER_ACCOUNT_SNAPSHOT_INCOMPLETE':
      return 'Les données du compte sont trop anciennes et le broker a renvoyé des données incomplètes. Réessayez dans deux minutes.';
  }
  return 'Les données du compte sont trop anciennes et n’ont pas pu être actualisées auprès du broker. Réessayez dans deux minutes.';
}

export function tradeFlowErrorMessage(error: unknown, fallback: string): string {
  if (!(error instanceof HttpErrorResponse)) {
    return fallback;
  }

  const refusal = serviceRefusal(error);
  if (refusal) return refusal.detail;

  const code = error.error?.code;
  switch (code) {
    case 'OPPORTUNITY_NOT_ELIGIBLE':
    case 'TRADE_PLAN_EXPIRED':
      return 'Cette opportunité ou ce plan n’est plus actif.';
    case 'TRADE_PLAN_NOT_FOUND':
    case 'OPPORTUNITY_NOT_FOUND':
      return 'Ce plan ou cette opportunité est introuvable.';
    case 'VERSION_CONFLICT':
    case 'STALE_VERSION':
    case 'VERSION_MISMATCH':
      return 'Ce plan a changé. Rechargez-le avant de recommencer.';
    case 'ACCOUNT_FORBIDDEN':
    case 'BROKER_ACCOUNT_FORBIDDEN':
      return 'Ce compte de trading ne vous est pas accessible.';
    case 'DECISION_NOT_AUTHORIZED':
    case 'RISK_DECISION_REJECTED':
      return 'Le contrôle du risque n’autorise pas ce trade.';
    case 'RISK_PREFLIGHT_REJECTED':
      return 'Ce trade dépasse les limites de risque actuelles. Consultez les règles bloquantes.';
    case 'RISK_PREFLIGHT_UNAVAILABLE':
      return 'Les données nécessaires au contrôle du risque sont indisponibles. Aucun plan n’a été préparé. Réessayez plus tard.';
  }

  if (error.status === 404) return 'L’élément demandé est introuvable.';
  if (error.status === 403) return 'Vous n’avez pas l’autorisation de faire cette action.';
  if (error.status === 409) {
    return 'L’action a été refusée dans l’état actuel, sans raison précise. Rechargez la page avant de recommencer.';
  }
  if (error.status === 422) return 'L’action a été refusée par les règles de Trading OS.';
  if (error.status >= 500 || error.status === 0) {
    return 'Les services de trading sont temporairement indisponibles. Réessayez plus tard.';
  }

  return fallback;
}
