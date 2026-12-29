import { ComponentFixture, TestBed } from '@angular/core/testing';
import {
  MarketThesisEvidence,
  MarketThesisResponse,
} from '../../../core/models/market-thesis.model';
import { ThesisReadiness } from './thesis-readiness';

describe('ThesisReadiness', () => {
  let fixture: ComponentFixture<ThesisReadiness>;

  const evidence = (value: Partial<MarketThesisEvidence>) =>
    ({ required: true, availability: 'UNAVAILABLE', ...value }) as MarketThesisEvidence;

  const coverage = evidence({
    source: 'NEWS_SERVICE',
    reference: 'NEWS_CALENDAR_COVERAGE_PARTIAL',
    required: false,
    explanation: 'The economic calendar does not cover EUR; no absence of risk is inferred',
  });

  async function render(value: Partial<MarketThesisResponse>): Promise<void> {
    fixture = TestBed.createComponent(ThesisReadiness);
    fixture.componentRef.setInput('thesis', {
      state: 'NO_TRADE',
      scenario: null,
      missingEvidence: [],
      contradictingEvidence: [],
      ...value,
    } as MarketThesisResponse);
    await fixture.whenStable();
  }

  const text = (id: string): string | undefined =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`)?.textContent;

  it('separates missing information from a market that does not confirm', async () => {
    await render({
      missingEvidence: [
        evidence({ source: 'NEWS_SERVICE', reference: 'NEWS_CONTEXT_UNAVAILABLE' }),
        evidence({ source: 'MOMENTUM', reference: 'MOMENTUM_NEUTRAL' }),
      ],
      contradictingEvidence: [
        evidence({
          source: 'NEWS_SERVICE',
          reference: 'BLOCKING_EVENT_RISK',
          severity: 'BLOCKING',
          required: false,
        }),
      ],
    });

    expect(text('readiness-missing')).toContain('Le calendrier économique n’a pas pu être lu.');
    expect(text('readiness-missing')).not.toContain('élan');
    expect(text('readiness-market')).toContain('L’élan du marché ne donne pas de direction.');
    expect(text('readiness-market')).toContain('Une annonce économique importante est proche.');
  });

  it('does not present optional missing evidence as a blocker', async () => {
    await render({
      missingEvidence: [
        evidence({ source: 'VOLUME', reference: 'VOLUME_NOT_IMPLEMENTED', required: false }),
      ],
    });

    expect(text('readiness-missing')).toBeUndefined();
    expect(text('thesis-readiness')).toContain('L’analyse n’a pas retenu ce marché');
  });

  it('keeps the calendar limit visible when a plan is possible', async () => {
    await render({ state: 'CANDIDATE', missingEvidence: [coverage] });

    expect(text('thesis-readiness')).toContain('Un plan peut être préparé');
    expect(text('readiness-limit')).toContain('ne couvre que les annonces américaines');
    expect(text('readiness-limit')).toContain('Les annonces en EUR (BCE par exemple)');
  });

  it('names an unknown blocker instead of hiding it', async () => {
    await render({ missingEvidence: [evidence({ source: 'OTHER', reference: 'NEW_CODE' })] });

    expect(text('readiness-missing')).toContain('NEW_CODE');
  });
});
