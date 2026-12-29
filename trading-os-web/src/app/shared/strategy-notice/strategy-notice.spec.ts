import { TestBed } from '@angular/core/testing';

import { OpportunityStrategy } from '../../core/models/opportunity.model';
import { StrategyNotice } from './strategy-notice';

describe('StrategyNotice', () => {
  const bootstrap: OpportunityStrategy = {
    strategyId: '0a10c7e2-9d1e-4f5a-b6c8-123456789001',
    version: 1,
    name: 'Legacy OHLC Trend',
    validationStatus: 'UNVALIDATED',
  };

  function render(strategy: OpportunityStrategy | null | undefined, compact = false): string {
    const fixture = TestBed.createComponent(StrategyNotice);
    fixture.componentRef.setInput('strategy', strategy);
    fixture.componentRef.setInput('compact', compact);
    fixture.detectChanges();
    return fixture.nativeElement.textContent.replace(/\s+/g, ' ').trim();
  }

  it('says that the strategy is not validated, and why', () => {
    const text = render(bootstrap);

    expect(text).toContain('Stratégie non validée');
    expect(text).toContain('Legacy OHLC Trend, version 1');
    expect(text).toContain('réagit à toute variation du prix');
    expect(text).toContain('Le score n’est pas une probabilité de réussite.');
  });

  it('does not describe another strategy as reacting to any price change', () => {
    const text = render({ ...bootstrap, strategyId: 'other' });

    expect(text).toContain('Stratégie non validée');
    expect(text).not.toContain('toute variation');
  });

  it.each([null, undefined, { ...bootstrap, validationStatus: 'UNKNOWN' as const }])(
    'never presents an unreadable state as validated',
    (strategy) => {
      const text = render(strategy);

      expect(text).toContain('Validation de la stratégie inconnue');
      expect(text).not.toContain('Stratégie validée');
    },
  );

  it('shows a validated strategy without calling its score a probability', () => {
    const text = render({ ...bootstrap, strategyId: 'other', validationStatus: 'VALIDATED' });

    expect(text).toContain('Stratégie validée');
    expect(text).toContain('Le score n’est pas une probabilité');
  });

  it('shows only the label in a list', () => {
    expect(render(bootstrap, true)).toBe('Stratégie non validée');
  });
});
