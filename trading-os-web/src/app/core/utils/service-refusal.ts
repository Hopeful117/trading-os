import { HttpErrorResponse } from '@angular/common/http';

export type NextStep = 'CORRECT_REQUEST' | 'RETRY_LATER' | 'ACT_FIRST' | 'CHECK_OUTCOME';

/** A refusal in the form of ADR-108: the sentence is written for the trader by the service. */
export interface ServiceRefusal {
  code: string;
  detail: string;
  nextStep: NextStep;
}

const NEXT_STEPS: readonly string[] = [
  'CORRECT_REQUEST',
  'RETRY_LATER',
  'ACT_FIRST',
  'CHECK_OUTCOME',
] satisfies NextStep[];

export const WRONG_PASSWORD_CODE = 'STEP_UP_AUTHENTICATION_FAILED';

export function serviceRefusal(error: unknown): ServiceRefusal | null {
  const body = error instanceof HttpErrorResponse ? error.error : null;
  return typeof body?.code === 'string' &&
    typeof body.detail === 'string' &&
    NEXT_STEPS.includes(body.nextStep)
    ? { code: body.code, detail: body.detail, nextStep: body.nextStep }
    : null;
}

/** The sentence of the service, or the one of the page when no service gave a reason. */
export function refusalMessage(error: unknown, fallback: string): string {
  return serviceRefusal(error)?.detail ?? fallback;
}

/** Like {@link refusalMessage}, with a sentence for the HTTP status when no service gave a reason. */
export function errorMessage(error: unknown, fallback: string): string {
  const refusal = serviceRefusal(error);
  if (refusal) return refusal.detail;
  if (!(error instanceof HttpErrorResponse)) return fallback;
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

/**
 * Whether an order or a close may have been sent although the request failed. Only a clear refusal
 * proves the contrary. A conflict without a next step can come from any stage of the request.
 */
export function mayHaveBeenSent(error: unknown): boolean {
  const refusal = serviceRefusal(error);
  if (refusal) return refusal.nextStep === 'CHECK_OUTCOME';
  if (!(error instanceof HttpErrorResponse)) return true;
  return error.status < 400 || error.status >= 500 || [408, 409].includes(error.status);
}
