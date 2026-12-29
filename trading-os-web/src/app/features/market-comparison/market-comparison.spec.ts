import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  provideHttpClientTesting,
  TestRequest,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import {
  ComparedMarket,
  MarketComparison,
  MarketLinks,
  MarketSituation,
} from '../../core/models/market-comparison.model';
import { MarketResponse } from '../../core/models/market-response';
import { MarketComparisonPage } from './market-comparison';

const KEY = 'market-comparison-choice';

const catalogue = (count = 3): MarketResponse[] => [
  ...Array.from({ length: count }, (_, index) => market(`c${index + 1}`, `AAA/C${index + 1}`)),
  { ...market('k1', 'BTC/USD'), provider: 'KRAKEN' },
  { ...market('u1', 'XXX/YYY'), identityResolved: false },
];

function market(marketId: string, symbol: string): MarketResponse {
  return {
    marketId,
    provider: 'CTRADER',
    symbol,
    baseAsset: symbol.split('/')[0],
    quoteAsset: symbol.split('/')[1],
    identityResolved: true,
    marketState: { tradingStatus: 'OPEN', tradable: true, closureReason: '', lastUpdated: '' },
    marketConstraints: {
      minimumOrderSize: 1,
      minimumCost: 0,
      tickSize: 0.1,
      quantityPrecision: 0,
      pricePrecision: 1,
    },
  };
}

const compared = (marketId: string, change: Partial<ComparedMarket> = {}): ComparedMarket => ({
  marketId,
  provider: 'CTRADER',
  symbol: `AAA/${marketId.toUpperCase()}`,
  price: { value: 1.175, source: 'LAST_TRADE', ageSeconds: 5 },
  trends: [{ interval: 'FOUR_HOURS', direction: 'UP', phase: 'PULLBACK' }],
  situations: [],
  warnings: [],
  ...change,
});

const situation = (
  type: string,
  intervals: string[],
  direction: string | null,
  level: 'HIGH' | 'LOW' | null,
): MarketSituation => ({
  type,
  intervals,
  direction,
  level: level && {
    price: 1.18,
    type: level,
    at: '2026-12-28T10:00:00Z',
    distance: 0.005,
    distanceInAtr: 0.4,
  },
});

const comparison: MarketComparison = {
  comparedAt: '2026-12-29T18:00:00Z',
  withSituation: [
    compared('c1', { situations: [situation('NEAR_LEVEL', ['ONE_HOUR'], null, 'HIGH')] }),
  ],
  withoutSituation: [compared('c2')],
  notRead: [{ marketId: 'c3', reason: 'TIME_LIMIT' }],
};

const links: MarketLinks = {
  calculatedAt: '2026-12-29T18:00:20Z',
  rules: { linkedFrom: 0.7, linkDays: 60, minimumCurrencies: 3 },
  currencies: {
    problem: null,
    until: 'LAST_FINISHED_DAY',
    marketsLeftOut: [{ market: 'XAU/USD', reason: 'NOT_A_CURRENCY_PAIR' }],
    periods: [
      {
        days: 5,
        sinceCloseOf: '2026-12-21',
        currencies: [
          { currency: 'EUR', changePercent: 0.42 },
          { currency: 'USD', changePercent: -0.31 },
        ],
      },
    ],
  },
  links: [
    { first: 'EUR/USD', second: 'USD/CHF', value: -0.91, days: 60, linked: true },
    { first: 'EUR/USD', second: 'GBP/USD', value: 0.82, days: 60, linked: true },
    { first: 'EUR/USD', second: 'XAU/USD', value: 0.2, days: 60, linked: false },
  ],
  notCalculated: [
    { first: 'EUR/USD', second: 'US30', commonDays: 12, reason: 'NOT_ENOUGH_COMMON_DAYS' },
  ],
  notRead: [{ marketId: 'c3', symbol: null, reason: 'OLD_DATA' }],
};

describe('MarketComparisonPage', () => {
  let fixture: ComponentFixture<MarketComparisonPage>;
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.removeItem(KEY);
    TestBed.configureTestingModule({
      imports: [MarketComparisonPage],
      providers: [provideRouter([]), provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    localStorage.removeItem(KEY);
  });

  async function settle() {
    fixture.detectChanges();
    await fixture.whenStable();
  }

  async function open(markets = catalogue()) {
    fixture = TestBed.createComponent(MarketComparisonPage);
    await settle();
    http.expectOne('/api/v1/markets').flush(markets);
    await settle();
  }

  const all = (testId: string): HTMLElement[] => [
    ...fixture.nativeElement.querySelectorAll(`[data-testid="${testId}"]`),
  ];
  const texts = (testId: string) =>
    all(testId).map((element) =>
      element.innerHTML
        .replace(/<[^>]*>/g, ' ')
        .replace(/\s+/g, ' ')
        .trim(),
    );
  const start = () => all('start')[0] as HTMLButtonElement;

  const asked = (read: string): TestRequest =>
    http.expectOne((request) => request.url === `/api/v1/intelligence/${read}`);

  async function click(element: HTMLElement) {
    element.click();
    await settle();
  }

  async function compare(first = comparison, second = links) {
    await click(start());
    asked('market-comparison').flush(first);
    await settle();
    asked('market-links').flush(second);
    await settle();
  }

  it('chooses the cTrader markets the first time, ten at most, and reads nothing alone', async () => {
    await open(catalogue(12));

    expect(all('chosen')).toHaveLength(10);
    expect(texts('choice')[0]).toContain('10 sur 10');
    expect(all('search')).toHaveLength(0);
    expect(start().disabled).toBe(false);
  });

  it('keeps the choice in the browser and removes a market that no longer exists', async () => {
    localStorage.setItem(KEY, JSON.stringify(['k1', 'gone', 'c2']));
    await open();

    expect(texts('chosen')).toEqual(['BTC/USD Kraken ×', 'AAA/C2 cTrader ×']);
    await click(all('chosen')[0]);
    expect(JSON.parse(localStorage.getItem(KEY)!)).toEqual(['c2']);
    expect(start().disabled).toBe(true);
    expect(texts('choice-problem')).toEqual(['Choisissez au moins 2 marchés.']);

    const search = all('search')[0] as HTMLInputElement;
    search.value = 'btcusd';
    search.dispatchEvent(new Event('input'));
    await settle();
    await click(all('found')[0]);
    expect(JSON.parse(localStorage.getItem(KEY)!)).toEqual(['c2', 'k1']);
    expect(start().disabled).toBe(false);
  });

  it('ignores a damaged choice, and never offers a market that cannot be read', async () => {
    localStorage.setItem(KEY, '{');
    await open();

    expect(all('chosen')).toHaveLength(3);
    fixture.componentInstance.search('xxx');
    await settle();
    expect(all('found')).toHaveLength(0);
  });

  it('reads the links after the comparison, and a second start does nothing', async () => {
    await open();
    await click(start());
    expect(start().disabled).toBe(true);
    fixture.componentInstance.start(catalogue().slice(0, 2));

    const first = asked('market-comparison');
    expect(first.request.params.get('marketIds')).toBe('c1,c2,c3');
    http.expectNone((request) => request.url.endsWith('/market-links'));
    first.flush(comparison);
    await settle();
    expect(texts('with-situation')[0]).toContain('AAA/C1');
    expect(start().disabled).toBe(true);

    asked('market-links').flush(links);
    await settle();
    expect(start().disabled).toBe(false);
    expect(all('choice-changed')).toHaveLength(0);
    await click(all('chosen')[0]);
    expect(all('choice-changed')).toHaveLength(1);
  });

  it('separates the markets with, without and not read', async () => {
    await open();
    await compare();

    const [found] = texts('with-situation');
    expect(found).toContain('Prix près d’un sommet à 1.18, en 1 heure');
    expect(found).toContain('0.005 au-dessus, 0.4 ATR');
    expect(all('with-situation')[0].querySelector('a')!.getAttribute('href')).toBe('/markets/c1');
    expect(texts('without-situation')[0]).toContain('AAA/C2');
    expect(texts('without-situation')[0]).not.toContain('AAA/C3');
    expect(texts('not-read')[0]).toContain('AAA/C3 (cTrader) : le temps de lecture était dépassé');
  });

  it('separates two markets with the same symbol and the same provider', async () => {
    await open([
      { ...market('c1', 'EUR/USD'), productType: 'CFD' },
      { ...market('c2', 'EUR/USD'), productType: 'SPOT' },
    ]);
    expect(texts('chosen')).toEqual(['EUR/USD cTrader, CFD ×', 'EUR/USD cTrader, Spot ×']);
    await compare({
      ...comparison,
      withSituation: [compared('c1', { symbol: 'EUR/USD' })],
      withoutSituation: [compared('c2', { symbol: 'EUR/USD' })],
      notRead: [],
    });

    expect(texts('with-situation')[0]).toContain('EUR/USD (cTrader, CFD)');
    expect(texts('without-situation')[0]).toContain('EUR/USD (cTrader, Spot)');
  });

  it('says when the price is back on the other side of a break', async () => {
    const broken = (direction: string, distance: number): MarketSituation => {
      const value = situation('STRUCTURE_BREAK', ['FOUR_HOURS'], direction, 'HIGH');
      return { ...value, level: { ...value.level!, distance } };
    };
    await open();
    for (const [direction, distance, back] of [
      ['UP', 0.005, true],
      ['UP', -0.005, false],
      ['DOWN', -0.005, true],
      ['DOWN', 0.005, false],
    ] as const) {
      await compare({
        ...comparison,
        withSituation: [compared('c1', { situations: [broken(direction, distance)] })],
      });
      expect(texts('with-situation')[0].includes('repassé de l’autre côté')).toBe(back);
    }
  });

  it('has a sentence for each situation and each warning', async () => {
    await open();
    await compare({
      ...comparison,
      withSituation: [
        compared('c1', {
          situations: [
            situation('PULLBACK_IN_TREND', ['FOUR_HOURS', 'ONE_HOUR'], 'UP', null),
            situation('ALIGNED_TREND', ['FOUR_HOURS', 'ONE_HOUR'], 'DOWN', null),
            situation('NEAR_DAY_OR_WEEK_LEVEL', ['ONE_DAY'], null, 'HIGH'),
            situation('NEAR_DAY_OR_WEEK_LEVEL', ['ONE_WEEK'], null, 'LOW'),
            situation('STRUCTURE_BREAK', ['ONE_HOUR'], 'DOWN', 'LOW'),
            situation('NEW_TYPE', ['ONE_HOUR'], null, null),
          ],
          warnings: [
            { type: 'EXTENDED_MOVE', interval: 'ONE_HOUR' },
            { type: 'ABNORMAL_ATR', interval: 'FOUR_HOURS' },
            { type: 'USUAL_DAILY_RANGE_USED', interval: 'ONE_DAY' },
            { type: 'TIMEFRAMES_DISAGREE', interval: null },
            { type: 'OLD_DATA', interval: 'ONE_DAY' },
            { type: 'MISSING_DATA', interval: 'FIFTEEN_MINUTES' },
          ],
        }),
      ],
    });

    const [page] = texts('with-situation');
    for (const sentence of [
      'Repli dans une tendance. Tendance à la hausse en 4 heures et 1 heure',
      'Tendance à la baisse en 4 heures et 1 heure',
      'Prix près du plus haut du jour précédent, à 1.18',
      'Prix près du plus bas de la semaine précédente, à 1.18',
      'Cassure vers le bas d’un creux à 1.18, en 1 heure',
      'Situation inconnue de cette page',
      'Prix déjà loin de sa moyenne en 1 heure',
      'ATR inhabituel en 4 heures',
      'Le mouvement habituel d’un jour est déjà fait',
      'Les durées se contredisent',
      'Données anciennes en 1 jour',
      'Données absentes ou incomplètes en 15 minutes',
    ]) {
      expect(page).toContain(sentence);
    }
    expect(page).not.toMatch(/[A-Z]+_[A-Z]+/);
  });

  it('shows the currencies, the links and the pairs that were not calculated', async () => {
    await open();
    await compare();

    expect(texts('period')[0]).toContain('5 jours');
    expect(texts('period')[0]).toContain('EUR +0.42 % USD -0.31 %');
    expect(texts('currencies')[0]).toContain('Jusqu’au dernier jour terminé');
    expect(texts('currencies')[0]).toContain('XAU/USD, qui n’est pas une paire de devises');
    expect(texts('linked')[0]).toContain('EUR/USD et USD/CHF en sens opposé -0.91 sur 60 jours');
    expect(texts('linked')[0]).toContain('EUR/USD et GBP/USD ensemble 0.82');
    expect(texts('linked')[0]).not.toContain('XAU/USD');
    expect(texts('not-linked')[0]).toContain('EUR/USD et XAU/USD');
    expect(texts('not-linked')[0]).not.toContain('US30');
    expect(texts('links')[0]).toContain('US30 : lien non calculé, seulement 12 jours en commun');
    expect(texts('links')[0]).toContain('AAA/C3 (cTrader) : liens non calculés');
  });

  it('gives the reason of a missing ranking, and never says that nothing is linked without pairs', async () => {
    await open();
    await compare(comparison, {
      ...links,
      currencies: {
        problem: 'NOT_ENOUGH_CURRENCIES',
        until: null,
        marketsLeftOut: [],
        periods: [],
      },
      links: [],
    });

    expect(texts('currencies')[0]).toContain('il faut au moins 3 devises');
    expect(texts('linked')[0]).toBe('Aucune paire n’a pu être calculée.');
  });

  it('keeps one part when the other fails', async () => {
    await open();
    await click(start());
    asked('market-comparison').flush(
      { code: 'X', detail: 'Lecture impossible pour le moment.', nextStep: 'RETRY_LATER' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    await settle();
    asked('market-links').flush(links);
    await settle();
    expect(texts('comparison-error')).toEqual(['Lecture impossible pour le moment.']);
    expect(all('links')).toHaveLength(1);

    await click(start());
    asked('market-comparison').flush(comparison);
    await settle();
    asked('market-links').error(new ProgressEvent('error'));
    await settle();
    expect(all('comparison-error')).toHaveLength(0);
    expect(all('with-situation')).toHaveLength(1);
    expect(all('links-error')).toHaveLength(1);
    expect(all('links')).toHaveLength(0);
  });

  it('reads the catalogue again after a failure', async () => {
    fixture = TestBed.createComponent(MarketComparisonPage);
    await settle();
    http.expectOne('/api/v1/markets').error(new ProgressEvent('error'));
    await settle();
    expect(all('catalogue-error')).toHaveLength(1);

    fixture.componentInstance.catalogueRequests$.next();
    http.expectOne('/api/v1/markets').flush(catalogue());
    await settle();
    expect(all('chosen')).toHaveLength(3);
  });
});
