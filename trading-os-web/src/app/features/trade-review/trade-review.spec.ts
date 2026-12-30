import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { ReviewedIdea, ReviewedTrade, TradeReview } from '../../core/models/trade-review.model';
import { TradeReviewPage } from './trade-review';

const idea = (change: Partial<ReviewedIdea> = {}): ReviewedIdea => ({
  ideaId: 'i1',
  origin: 'CLAUDE',
  symbol: 'EUR/USD',
  direction: 'LONG',
  checkedAt: '2026-12-28T10:00:00Z',
  entryPrice: 1.1,
  stopLoss: 1.09,
  firstTarget: 1.13,
  outcome: 'FIRST_TARGET',
  reason: null,
  r: 3,
  ...change,
});

const trade = (change: Partial<ReviewedTrade> = {}): ReviewedTrade => ({
  tradeId: 't1',
  symbol: 'EUR/USD',
  direction: 'LONG',
  quantity: 10000,
  openedAt: '2026-12-28T10:00:00Z',
  closedAt: '2026-12-28T15:00:00Z',
  entryPrice: 1.1002,
  exitPrice: 1.12,
  grossResult: 198,
  fee: 5,
  swap: -0.5,
  netResult: 192.5,
  costsProblem: null,
  planId: 'p1',
  planVersion: 2,
  plannedRisk: 100,
  resultInR: 1.93,
  riskProblem: null,
  ideaId: 'i1',
  idea: idea(),
  difference: { total: -1.07, entryPrice: -0.02, costs: -0.05, rest: -1 },
  ...change,
});

const review = (change: Partial<TradeReview> = {}): TradeReview => ({
  from: '2026-11-30T10:00:00Z',
  until: '2026-12-30T10:00:00Z',
  currency: 'USD',
  executionMode: 'LIVE',
  totals: {
    trades: 1,
    withNetResult: 1,
    netResult: 192.5,
    withResultInR: 1,
    resultInR: 1.93,
    averageInR: null,
    tradesForAnAverage: 30,
  },
  trades: [trade()],
  ideasRead: true,
  ideasWithoutTrade: [],
  ...change,
});

describe('TradeReviewPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<TradeReviewPage>;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [TradeReviewPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(TradeReviewPage);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  const accounts = () => {
    http
      .expectOne((request) => request.url.endsWith('/accounts'))
      .flush([
        { accountId: 'a1', name: 'FTMO' },
        { accountId: 'a2', name: 'Essai' },
      ]);
    fixture.detectChanges();
  };
  const request = (accountId = 'a1') =>
    http.expectOne((one) => one.url.endsWith(`/v1/accounts/${accountId}/trade-review`));
  const show = (value: TradeReview) => {
    accounts();
    request().flush(value);
    fixture.detectChanges();
  };
  const text = (testId: string) =>
    (fixture.nativeElement as HTMLElement)
      .querySelector(`[data-testid="${testId}"]`)
      ?.textContent?.replace(/\s+/g, ' ')
      .trim();
  const press = (label: string) => {
    const buttons: HTMLButtonElement[] = Array.from(
      fixture.nativeElement.querySelectorAll('button'),
    );
    buttons.find((button) => button.textContent?.trim() === label)?.click();
    fixture.detectChanges();
  };

  it('shows the net result, the result in R and each part of the difference', () => {
    show(review());

    expect(text('totals')).toContain('+192.50 USD');
    expect(text('totals')).toContain('+1.93 R');
    expect(text('trade')).toContain('Commissions et frais de nuit−5.50');
    expect(text('idea')).toContain('Idée de Claude : +3.00 R, premier objectif touché.');
    expect(text('idea')).toContain('Différence avec l’idée−1.07 R');
    expect(text('idea')).toContain('Prix d’entrée−0.02 R');
    expect(text('idea')).toContain('Frais−0.05 R');
    expect(text('idea')).toContain('Le reste : sortie, stop ou taille−1.00 R');
    expect(
      fixture.nativeElement.querySelector('[data-testid="trade"] a').getAttribute('href'),
    ).toBe('/trade-planning/plans/p1/versions/2');
  });

  it('gives no average with few trades', () => {
    show(review());

    expect(text('average')).toContain('Pas de moyenne avant 30 trades');
  });

  it('gives the average once the server calculated it', () => {
    const totals = { ...review().totals, trades: 30, withResultInR: 30, averageInR: 0.2 };
    show(review({ totals }));

    expect(text('average')).toContain('+0.20 R par trade, sur 30 trades');
  });

  it('says what is missing and never shows a gross result as a net one', () => {
    show(
      review({
        trades: [
          trade({
            netResult: null,
            fee: null,
            swap: null,
            resultInR: null,
            costsProblem: 'DEALS_MISSING',
            riskProblem: 'NO_PLAN',
            planId: null,
            planVersion: null,
            ideaId: null,
            idea: null,
            difference: null,
          }),
        ],
      }),
    );

    expect(text('trade')).toContain('Net inconnu');
    expect(text('trade')).toContain('les frais n’ont pas tous été lus');
    expect(text('trade')).toContain('Aucun plan rattaché');
    expect(text('idea')).toBeUndefined();
  });

  it('shows what happened to the ideas without a trade', () => {
    show(
      review({
        trades: [],
        ideasWithoutTrade: [
          {
            idea: idea({ outcome: 'NOT_MEASURABLE', reason: 'MISSING_CANDLES', r: null }),
            fate: 'NO_PLAN',
            planId: null,
            planVersion: null,
          },
        ],
      }),
    );

    expect(text('no-trade')).toBeDefined();
    expect(text('idea-without-trade')).toContain('Aucun plan');
    expect(text('idea-without-trade')).toContain('non mesurable : des bougies manquent');
  });

  it('keeps the real results when the ideas could not be read', () => {
    show(review({ ideasRead: false, trades: [trade({ idea: null, difference: null })] }));

    expect(text('ideas-missing')).toContain('n’ont pas pu être lues');
    expect(text('trade')).toContain('+192.50 USD');
    expect(fixture.nativeElement.textContent).not.toContain('Aucune idée sans trade');
  });

  it('marks a simulated account', () => {
    show(review({ executionMode: 'PAPER' }));

    expect(text('totals')).toContain('compte simulé');
  });

  it('reads again for another period or account, and remembers the account', () => {
    show(review());
    press('7 jours');
    const week = request();
    const days =
      Date.parse(week.request.params.get('until')!) - Date.parse(week.request.params.get('from')!);
    expect(days).toBe(7 * 86_400_000);
    week.flush(review());
    fixture.detectChanges();

    const select: HTMLSelectElement = fixture.nativeElement.querySelector('select');
    select.value = 'a2';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    request('a2').flush(review());

    expect(localStorage.getItem('trade-review-account')).toBe('a2');
  });

  it('explains a failure and can read again', () => {
    accounts();
    request().flush(null, { status: 503, statusText: 'x' });
    fixture.detectChanges();
    expect(text('review-error')).toBeTruthy();

    press('Relire');
    show(review());
    expect(text('review-error')).toBeUndefined();
  });

  it('says when there is no account', () => {
    http.expectOne((one) => one.url.endsWith('/accounts')).flush([]);
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('Aucun compte');
  });
});
