import { HttpErrorResponse } from '@angular/common/http';
import { errorMessage } from './service-refusal';
import { tradePreparationFailure } from './trade-flow-error';

describe('errorMessage', () => {
  it('does not present every conflict as a changed plan', () => {
    const message = errorMessage(new HttpErrorResponse({ status: 409 }), 'fallback');

    expect(message).toContain('sans raison précise');
    expect(message).not.toContain('Ce plan a changé');
  });

  it('shows the sentence of the service when it follows ADR-108', () => {
    const error = new HttpErrorResponse({
      status: 409,
      error: { code: 'MARKET_CLOSED', detail: 'Le marché est fermé.', nextStep: 'RETRY_LATER' },
    });

    expect(errorMessage(error, 'fallback')).toBe('Le marché est fermé.');
  });

  it('uses the safe fallback for an unknown client error', () => {
    const error = new HttpErrorResponse({ status: 400 });

    expect(errorMessage(error, 'Safe fallback')).toBe('Safe fallback');
  });

  it('never shows a technical message', () => {
    const error = new HttpErrorResponse({
      status: 422,
      error: { code: 'RISK_PREFLIGHT_REJECTED', message: 'MAX_EXPOSURE: internal detail' },
    });

    expect(errorMessage(error, 'fallback')).not.toContain('internal detail');
  });

  it('preserves structured risk preflight details for the preparation view', () => {
    const error = new HttpErrorResponse({
      status: 422,
      error: {
        code: 'RISK_PREFLIGHT_REJECTED',
        message: 'Risk feasibility check rejected the Trade Plan',
        retryable: true,
        reasons: [{ code: 'MAX_EXPOSURE', severity: 'BLOCKING', message: 'Too much exposure' }],
        warnings: [],
        metrics: { exposureRatio: 0.06 },
      },
    });

    expect(tradePreparationFailure(error)).toMatchObject({
      code: 'RISK_PREFLIGHT_REJECTED',
      retryable: true,
      metrics: { exposureRatio: 0.06 },
    });
    expect(tradePreparationFailure(error)?.reasons[0].code).toBe('MAX_EXPOSURE');
  });

  it.each([500, 503, 0])('maps service failure status %s to an actionable message', (status) => {
    const error = new HttpErrorResponse({ status });

    expect(errorMessage(error, 'fallback')).toBe(
      'Les services de trading sont temporairement indisponibles. Réessayez plus tard.',
    );
  });
});
