import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';

import {
  CheckedIdeas,
  IdeaRule,
  IdeaSummary,
  ProposedIdea,
  ProposedIdeas,
  RangeForecast,
} from '../../core/models/idea.model';
import { IdeasPage } from './ideas';

const NOW = new Date('2026-12-30T10:20:00Z');

const measure = {
  longestLifeHours: 24,
  revisedWithinMinutes: 60,
  finishedIdeasForAnAverage: 30,
  commissionsIncluded: false,
};
const summary = (origin: string, change: Partial<IdeaSummary> = {}): IdeaSummary => ({
  origin,
  revised: 0,
  waiting: 1,
  finished: 2,
  stops: 1,
  firstTargets: 1,
  closedAfterTime: 0,
  entryNotReached: 0,
  notMeasurable: 0,
  averageR: null,
  ...change,
});
const idea = (change: Partial<ProposedIdea> = {}): ProposedIdea => ({
  ideaId: 'i1',
  marketId: 'm1',
  symbol: 'EUR/USD',
  proposedAt: '2026-12-30T09:00:30Z',
  endsAt: '2026-12-31T09:00:00Z',
  direction: 'LONG',
  entryPrice: 1.1,
  stopLoss: 1.09,
  target: 1.13,
  context: {},
  result: null,
  ...change,
});
const rule = (change: Partial<IdeaRule> = {}): IdeaRule => ({
  name: 'BREAKOUT_AFTER_A_QUIET_DAY_V1',
  proof: 'NOT_PROVEN',
  stopInAtr: 1.5,
  targetInR: 3,
  pastTest: {
    from: '2021-01-03',
    to: '2026-06-30',
    trades: 1261,
    averageR: 0.04,
    lowR: -0.06,
    highR: 0.14,
    gainsOutOf100: 35,
  },
  real: summary('MARKET_INTELLIGENCE'),
  lastLooks: [
    { symbol: 'EUR/USD', marketId: 'm1', lookedAt: NOW.toISOString(), answer: 'IDEA', next: null },
    {
      symbol: 'GBP/USD',
      marketId: 'm2',
      lookedAt: '2026-12-30T10:00:30Z',
      answer: 'NO_SIGNAL',
      next: { candleClosesAt: '2026-12-30T11:00:00Z', buyAbove: 1.2712, sellBelow: 1.2641 },
    },
  ],
  open: [idea()],
  finished: [],
  olderIdeasLeftOut: 0,
  ...change,
});
const proposed = (change: Partial<IdeaRule> = {}): ProposedIdeas => ({
  readAt: NOW.toISOString(),
  rules: [rule(change)],
  measuredWith: measure,
});
const checked: CheckedIdeas = {
  since: '2026-11-30T10:00:00Z',
  rules: measure,
  byOrigin: [
    summary('TRADER', { finished: 30, averageR: -0.12 }),
    summary('CLAUDE', { revised: 1 }),
  ],
  ideas: [
    {
      ideaId: 'c1',
      origin: 'CLAUDE',
      symbol: 'XAU/USD',
      checkedAt: '2026-12-28T10:00:00Z',
      endsAt: '2026-12-29T10:00:00Z',
      direction: 'SHORT',
      entryPrice: 4310,
      stopLoss: 4320,
      targets: [4290],
      revised: false,
      result: { outcome: 'STOP', reason: null, r: -1, closedAt: null },
    },
  ],
  olderIdeasLeftOut: 0,
};
const forecast: RangeForecast = {
  marketId: 'm1',
  symbol: 'EUR/USD',
  startsAt: '2026-12-30T10:00:00Z',
  endsAt: '2026-12-30T14:00:00Z',
  levels: [{ timesOutOf100: 80, range: 0.0042, inAtr: 2.1, usualRange: 0.0051 }],
  medianAgainstUsualPercent: 82,
  announcements: {
    status: 'NONE_KNOWN',
    announcements: [],
    otherHighImportance: [],
    measured: null,
  },
  trackRecord: {
    status: 'NOT_VERIFIED_YET',
    verified: 12,
    neededToConclude: 100,
    seen: [{ timesOutOf100: 80, seenOutOf100: 75 }],
    byAnnouncement: [],
  },
};
const watched = (symbol: string, marketId: string | null) => ({ symbol, marketId });

describe('IdeasPage', () => {
  let http: HttpTestingController;
  let fixture: ComponentFixture<IdeasPage>;

  beforeEach(() => {
    vi.useFakeTimers();
    vi.setSystemTime(NOW);
    TestBed.configureTestingModule({
      imports: [IdeasPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(IdeasPage);
    fixture.detectChanges();
    vi.advanceTimersByTime(0);
    fixture.detectChanges();
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  const request = (end: string) => http.expectOne((one) => one.url.endsWith(end));
  const fail = (end: string) => request(end).flush(null, { status: 503, statusText: 'x' });
  const show = (ideas: ProposedIdeas = proposed()) => {
    request('/trade-ideas').flush(ideas);
    request('/checked-ideas').flush(checked);
    request('/market-watch/markets').flush({ markets: [] });
    fixture.detectChanges();
  };
  const texts = (testId: string): string[] =>
    Array.from<HTMLElement>(
      fixture.nativeElement.querySelectorAll(`[data-testid="${testId}"]`),
    ).map((element) => element.textContent!.replace(/\s+/g, ' ').trim());

  it('shows the open idea as not proven, and never a missing context as calm', () => {
    show();

    const [open] = texts('open-idea');
    expect(open).toContain('EUR/USD · Achat non prouvée');
    expect(open).toContain('Stop1.09');
    expect(open).toContain('Objectif1.13');
    expect(texts('context')).toEqual([
      'Annonces : non lues.',
      'Tendance sur 4 heures : non lue. Sur 1 heure : non lue.',
      'Chances de toucher les prix : non lues.',
    ]);
  });

  it('explains the context that was read', () => {
    const context = {
      currenciesNotCovered: 1,
      highImportanceAnnouncements: 0,
      trendFourHours: 1,
      trendOneHour: -1,
      stopTouchedInFourHoursOutOf100: 30,
      targetTouchedInFourHoursOutOf100: 4,
      chancesTrackRecord: 0,
    };
    show(proposed({ open: [idea({ context })] }));

    expect(texts('context')).toEqual([
      'Aucune annonce importante connue avant la fin. Le calendrier ne couvre pas tout le marché.',
      'Tendance sur 4 heures : dans le sens de l’idée. Sur 1 heure : contre l’idée.',
      'En quatre heures environ, stop touché 30 fois sur 100 et objectif 4 fois sur 100 (pas encore vérifié).',
    ]);
  });

  it('gives the reason without an idea, and the announced closes', () => {
    show();

    const [look] = texts('look');
    expect(texts('look')).toHaveLength(1);
    expect(look).toContain('GBP/USD');
    expect(look).toContain('Aucune idée ouverte. La dernière bougie n’a pas donné de signal.');
    expect(look).toContain('au-dessus de1.2712');
    expect(look).toContain('en dessous de1.2641');
    expect(look).toContain('Seule la fermeture compte');
  });

  it('hides the levels of a finished candle on a page that stays open', () => {
    show();
    vi.advanceTimersByTime(41 * 60_000);
    fixture.detectChanges();

    expect(texts('next')).toEqual([]);
    expect(texts('next-over')).toHaveLength(1);
    expect(texts('look')[0]).not.toContain('1.2712');
  });

  it('puts the past test next to the real results and keeps the three groups apart', () => {
    show();

    const [real] = texts('rule-results');
    expect(real).toContain('+0.04 R en moyenne après frais, sur 1261 trades de 2021 à 2026');
    expect(real).toContain('entre −0.06 R et +0.14 R. La chance peut expliquer ce résultat.');
    expect(real).toContain('Pas de moyenne avant 30 idées terminées');
    const [trader, claude] = texts('origin-results');
    expect(trader).toContain('Vos idées');
    expect(trader).toContain('Moyenne réelle : −0.12 R');
    expect(trader).not.toContain('XAU/USD');
    expect(claude).toContain('1 remplacée(s), non comptées');
    expect(claude).toContain('XAU/USD');
    expect(claude).toContain('−1.00 R stop touché');
  });

  it('shows each forecast with its chance, its usual range and its proof', () => {
    request('/trade-ideas').flush(proposed());
    request('/checked-ideas').flush(checked);
    request('/market-watch/markets').flush({
      markets: [watched('EUR/USD', 'm1'), watched('GBP/USD', 'm2'), watched('XAU/USD', null)],
    });
    request('/range-forecasts/m1').flush(forecast);
    fail('/range-forecasts/m2');
    fixture.detectChanges();

    const [euro, pound, gold] = texts('forecast');
    expect(euro).toContain('8 fois sur 10');
    expect(euro).toContain('au plus 0.0042');
    expect(euro).toContain('d’habitude 0.0051');
    expect(euro).toContain('Pas encore vérifié sur ce marché. 12 prévisions vérifiées');
    expect(pound).toContain('GBP/USD');
    expect(pound).not.toContain('fois sur');
    expect(gold).toContain('Marché pas encore lu');
  });

  it('warns before the values when an announcement is near, or cannot be checked', () => {
    request('/trade-ideas').flush(proposed());
    request('/checked-ideas').flush(checked);
    request('/market-watch/markets').flush({
      markets: [watched('EUR/USD', 'm1'), watched('GBP/USD', 'm2')],
    });
    request('/range-forecasts/m1').flush({
      ...forecast,
      announcements: {
        status: 'ANNOUNCEMENT',
        announcements: [{ title: 'FOMC Rate Decision', scheduledAt: '2026-12-30T13:00:00Z' }],
        otherHighImportance: [],
        measured: {
          timesOutOf100: 80,
          withAnnouncement: [
            { from: '2020-04', to: '2024-12', seenOutOf100: 26 },
            { from: '2025-01', to: '2026-06', seenOutOf100: 32 },
          ],
        },
      },
    });
    request('/range-forecasts/m2').flush({
      ...forecast,
      announcements: { ...forecast.announcements, status: 'UNKNOWN' },
    });
    fixture.detectChanges();

    const [euro, pound] = texts('announcement');
    expect(euro).toContain('FOMC Rate Decision');
    expect(euro).toContain('26 à 32 fois sur 100');
    expect(pound).toContain('Annonces non vérifiées');
    expect(pound).not.toContain('Aucune');
  });

  it('keeps the other parts when one cannot be read', () => {
    fail('/trade-ideas');
    request('/checked-ideas').flush(checked);
    fail('/market-watch/markets');
    fixture.detectChanges();

    expect(texts('proposed-error')).toHaveLength(1);
    expect(texts('forecasts-error')).toHaveLength(1);
    expect(texts('origin-results')).toHaveLength(2);
  });

  it('keeps the proposed ideas when the checked ones cannot be read, then reads again', () => {
    request('/trade-ideas').flush(proposed());
    fail('/checked-ideas');
    request('/market-watch/markets').flush({ markets: [] });
    fixture.detectChanges();
    expect(texts('checked-error')).toHaveLength(1);
    expect(texts('open-idea')).toHaveLength(1);

    fixture.nativeElement.querySelector('[data-testid="again"]').click();
    request('/trade-ideas').flush(proposed({ open: [] }));
    request('/checked-ideas').flush(checked);
    fixture.detectChanges();
    expect(texts('checked-error')).toEqual([]);
    expect(texts('look')).toHaveLength(2);
  });
});
