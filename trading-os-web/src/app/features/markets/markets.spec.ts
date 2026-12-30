import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { NEVER } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { MarketResponse } from '../../core/models/market-response';
import { MarketWatch, WatchedSituation } from '../../core/models/market-watch.model';
import {
  AccountMarket,
  WatchedMarket,
  WatchedMarketList,
} from '../../core/models/watched-market.model';
import { LivePriceService } from '../../core/services/live-price.service';
import { Markets } from './markets';

const LIST = '/market-watch/markets';
const WATCH = '/intelligence/market-watch';
const DETAILS = '/markets/by-ids';
const ACCOUNT = '/ctrader/markets';
const CONTRACT = {
  contractMultiplier: 1,
  contractSourceId: 'source',
  contractSourceVersion: 1,
  contractObservedAt: '2026-12-30T00:00:00Z',
};

const watched = (symbol: string, change: Partial<WatchedMarket> = {}): WatchedMarket => ({
  symbol,
  marketId: `id-${symbol}`,
  addedAt: '2026-12-30T08:00:00Z',
  lastReadingAt: '2026-12-30T16:00:00Z',
  lastProblem: null,
  lastFullReadingAt: '2026-12-30T16:00:00Z',
  ...change,
});

const list = (...markets: WatchedMarket[]): WatchedMarketList => ({
  provider: 'CTRADER',
  maximum: 10,
  readingEveryMinutes: 15,
  ideaMarkets: ['EUR/USD', 'GBP/USD'],
  markets,
});

const market = (symbol: string, change: Partial<MarketResponse> = {}): MarketResponse =>
  ({
    marketId: `id-${symbol}`,
    provider: 'CTRADER',
    symbol,
    productType: 'CFD',
    identityResolved: true,
    ...change,
  }) as MarketResponse;

const watch = (change: Partial<MarketWatch> = {}): MarketWatch => ({
  until: '2026-12-30T16:10:00Z',
  newSituations: [],
  olderNewSituationsLeftOut: 0,
  alreadyPresent: [],
  ...change,
});

const situation = (symbol: string, change: Partial<WatchedSituation> = {}): WatchedSituation => ({
  symbol,
  type: 'ALIGNED_TREND',
  intervals: ['FOUR_HOURS'],
  direction: 'UP',
  levelPrice: null,
  levelType: null,
  levelAt: null,
  absentAt: '2026-12-30T15:00:00Z',
  appearedAt: '2026-12-30T15:15:00Z',
  lastSeenAt: '2026-12-30T16:00:00Z',
  endedAt: null,
  ...change,
});

describe('Markets', () => {
  let fixture: ComponentFixture<Markets>;
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [Markets],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: LivePriceService, useValue: { price: () => NEVER } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Markets);
    fixture.detectChanges();
  });

  afterEach(() => {
    fixture.destroy();
    vi.useRealTimers();
  });

  const text = () => (fixture.nativeElement as HTMLElement).textContent!.replace(/\s+/g, ' ');
  const all = (id: string) =>
    [
      ...(fixture.nativeElement as HTMLElement).querySelectorAll(`[data-testid="${id}"]`),
    ] as HTMLElement[];

  function answer(method: string, end: string, body: object): void {
    http.expectOne((request) => request.method === method && request.url.endsWith(end)).flush(body);
    fixture.detectChanges();
  }

  /** Each reading of the list is followed by the situations, and by the details of its markets. */
  function answerList(
    value: WatchedMarketList,
    details: MarketResponse[] = [],
    situations: MarketWatch = watch(),
  ): void {
    answer('GET', LIST, value);
    answer('GET', WATCH, situations);
    if (value.markets.length > 0) answer('GET', DETAILS, details);
  }

  function search(value: string): void {
    const input = all('search')[0] as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function firstSearch(
    value: string,
    catalogue: MarketResponse[],
    account: AccountMarket[] = [],
  ): void {
    search(value);
    answer('GET', '/v1/markets', catalogue);
    answer('GET', ACCOUNT, account);
  }

  function click(id: string, index = 0): void {
    all(id)[index].click();
    fixture.detectChanges();
  }

  it('shows the problem of the last reading in French, before the situations', () => {
    answerList(
      list(
        watched('XAU/USD', { lastProblem: 'OLD_OR_MISSING_DATA', lastFullReadingAt: null }),
        watched('USD/JPY', { lastProblem: 'NEW_PROBLEM' }),
      ),
      [],
      watch({ alreadyPresent: [situation('XAU/USD')] }),
    );
    expect(text()).toContain('2 sur 10');
    const [gold, yen] = all('watched').map((row) => row.textContent);
    expect(gold).toContain('peut-être fermé');
    expect(gold).toContain('Aucune lecture complète');
    expect(gold).toContain('vu la dernière fois');
    expect(yen).toContain('il n’a pas pu être lu');
    expect(all('nothing')).toHaveLength(0);
    expect(text()).not.toContain('NEW_PROBLEM');
  });

  it('shows what is there now, and marks only what appeared in the last day', () => {
    answerList(
      list(watched('EUR/USD'), watched('GBP/USD'), watched('USD/JPY')),
      [],
      watch({
        newSituations: [
          situation('EUR/USD', { endedAt: '2026-12-30T16:00:00Z', direction: 'DOWN' }),
        ],
        alreadyPresent: [
          situation('EUR/USD', {
            type: 'NEAR_LEVEL',
            levelPrice: 1.18,
            levelType: 'HIGH',
            levelAt: '2026-12-29T08:00:00Z',
            appearedAt: '2026-12-29T08:00:00Z',
          }),
          situation('EUR/USD'),
          situation('USD/JPY', { absentAt: null }),
        ],
      }),
    );
    const [euro, pound, yen] = all('watched').map((row) => row.textContent!.replace(/\s+/g, ' '));
    expect(euro).toMatch(/nouveau Tendance à la hausse.*Prix près d’un sommet à 1\.18/);
    expect(euro).not.toContain('baisse');
    expect(euro.match(/nouveau/g)).toHaveLength(1);
    expect(pound).toContain('Rien de particulier');
    expect(yen).toContain('Déjà là');
    expect(yen).not.toContain('nouveau');
  });

  it('does not say that nothing is there before the watch has answered for the last reading', () => {
    answerList(
      list(watched('EUR/USD', { lastReadingAt: '2026-12-30T16:10:03Z' })),
      [],
      watch({ until: '2026-12-30T16:10:00Z' }),
    );
    expect(all('nothing')).toHaveLength(0);
    vi.advanceTimersByTime(5_000);
    answerList(list(watched('EUR/USD', { lastReadingAt: '2026-12-30T16:10:03Z' })));
    expect(all('nothing')).toHaveLength(0);
    vi.advanceTimersByTime(5_000);
    answerList(
      list(watched('EUR/USD', { lastReadingAt: '2026-12-30T16:10:03Z' })),
      [],
      watch({ until: '2026-12-30T16:10:08Z' }),
    );
    expect(all('nothing')).toHaveLength(1);
  });

  it('keeps the list when the situations and the details cannot be read', () => {
    answer('GET', LIST, list(watched('EUR/USD')));
    for (const end of [WATCH, DETAILS]) {
      http
        .expectOne((request) => request.url.endsWith(end))
        .flush(null, { status: 503, statusText: 'Down' });
    }
    fixture.detectChanges();
    expect(all('watched')).toHaveLength(1);
    expect(all('watch-error')).toHaveLength(1);
    expect(all('details-error')).toHaveLength(1);
    expect(all('nothing')).toHaveLength(0);
    expect(all('plan')).toHaveLength(0);
    expect(all('read-only')).toHaveLength(0);
  });

  it('offers a plan only for a market with a complete contract', () => {
    answerList(list(watched('EUR/USD'), watched('XAU/USD'), watched('GBP/USD')), [
      market('EUR/USD', CONTRACT),
      market('XAU/USD'),
      market('GBP/USD', { ...CONTRACT, contractObservedAt: null }),
    ]);
    expect(all('plan').map((link) => link.getAttribute('href'))).toEqual([
      '/trade-planning/manual?marketId=id-EUR%2FUSD',
    ]);
    expect(all('read-only')).toHaveLength(2);
  });

  it('reads the catalogue and the account at the first search only', () => {
    answerList(list(watched('EUR/USD')));
    http.expectNone((request) => request.url.endsWith('/v1/markets'));
    http.expectNone((request) => request.url.endsWith(ACCOUNT));
    firstSearch('eur', []);
    search('gbp');
    http.expectNone((request) => request.url.endsWith('/v1/markets'));
  });

  it('separates the markets with the same name, the closest name first', () => {
    answerList(list(watched('EUR/USD')));
    firstSearch('eur', [
      market('0G/EUR', { marketId: 'k0', provider: 'KRAKEN', productType: 'SPOT' }),
      market('EUR/USD', { marketId: 'k1', provider: 'KRAKEN', productType: 'SPOT' }),
      market('EUR/USD', CONTRACT),
      market('EUR/USD', { marketId: 'spot', productType: 'SPOT' }),
      market('EUR/CHF', { identityResolved: false }),
    ]);
    const known = all('known').map((row) => row.textContent!.replace(/\s+/g, ' '));
    expect(known).toHaveLength(2);
    expect(known[0]).toMatch(/CFD · ordre possible.*Déjà suivi/);
    expect(known[1]).toContain('Spot · lecture seule');
    expect(all('follow')).toHaveLength(0);
    expect(all('kraken').map((row) => row.textContent)).toEqual([
      expect.stringMatching(/EUR\/USD[^]*Kraken, Spot/),
      expect.stringContaining('0G/EUR'),
    ]);
  });

  it('says when some results are not shown', () => {
    answerList(list());
    firstSearch(
      'usd',
      Array.from({ length: 13 }, (_, index) => market(`M${index}/USD`)),
    );
    expect(all('known')).toHaveLength(12);
    expect(all('cut')).toHaveLength(1);
  });

  it('says that the watch is off without a market', () => {
    answerList(list());
    expect(all('off')).toHaveLength(1);
  });

  it('adds a known market with one click and follows its first reading', () => {
    answerList(list(watched('EUR/USD')));
    firstSearch('gbpusd', [
      market('GBP/USD'),
      market('GBP/USD', { marketId: 'spot', productType: 'SPOT' }),
    ]);
    expect(all('follow')).toHaveLength(1);
    click('follow');
    expect(all('remove')[0].hasAttribute('disabled')).toBe(true);

    const added = watched('GBP/USD', {
      addedAt: '2026-12-30T16:05:00Z',
      lastReadingAt: '2026-12-29T10:00:00Z',
    });
    answer('PUT', `${LIST}/id-GBP/USD`, list(watched('EUR/USD'), added));
    answerList(list(watched('EUR/USD'), added));
    expect(text()).toContain('Première lecture en cours');
    expect(text()).toContain('2 sur 10');

    vi.advanceTimersByTime(5_000);
    answerList(list(watched('EUR/USD'), watched('GBP/USD')));
    expect(text()).not.toContain('Première lecture en cours');
    vi.advanceTimersByTime(5_000);
    http.expectNone((request) => request.url.endsWith(LIST));
    vi.advanceTimersByTime(55_000);
    http.expectOne((request) => request.url.endsWith(LIST));
  });

  it('removes a market', () => {
    answerList(list(watched('EUR/USD')));
    click('remove');
    const request = http.expectOne((value) => value.method === 'DELETE');
    expect(request.request.params.get('symbol')).toBe('EUR/USD');
    request.flush(list());
    answerList(list());
    expect(all('off')).toHaveLength(1);
  });

  it('adds a market of the account only after its product type is confirmed', () => {
    answerList(list(watched('EUR/USD')));
    firstSearch(
      'yen',
      [],
      [
        { providerName: 'USDJPY', symbol: 'USD/JPY', description: 'US Dollar vs Yen' },
        { providerName: 'USDCHF', symbol: 'USD/CHF', description: null },
      ],
    );
    expect(all('other')).toHaveLength(1);

    click('add');
    http.expectNone((request) => request.method === 'POST');
    expect(all('confirm')[0].textContent).toContain('lecture seule');
    click('add-cfd');
    const request = http.expectOne((value) => value.method === 'POST');
    expect(request.request.body).toEqual({ providerName: 'USDJPY', productType: 'CFD' });
    request.flush(market('USD/JPY', { marketId: 'new' }));
    answer('PUT', `${LIST}/new`, list());
    answerList(list(watched('EUR/USD'), watched('USD/JPY')));
    expect(all('confirm')).toHaveLength(0);
    expect(text()).toContain('2 sur 10');
  });

  it('keeps the list and gives the reason when a change is refused', () => {
    answerList(list(watched('EUR/USD')));
    firstSearch('gbp', [market('GBP/USD')]);
    click('follow');
    http
      .expectOne((request) => request.method === 'PUT')
      .flush(
        { code: 'WATCH_LIST_FULL', detail: 'Dix marchés sont déjà suivis.', nextStep: 'ACT_FIRST' },
        { status: 409, statusText: 'Conflict' },
      );
    fixture.detectChanges();
    expect(all('change-error')[0].textContent).toContain('Dix marchés');
    expect(all('watched')).toHaveLength(1);
    expect(all('search')).toHaveLength(1);
  });

  it('still opens a market when the list is full, but adds none', () => {
    answerList(list(...Array.from({ length: 10 }, (_, index) => watched(`M${index}/USD`))));
    firstSearch('gbp', [market('GBP/USD')]);
    expect(all('full')).toHaveLength(1);
    expect(all('follow')[0].hasAttribute('disabled')).toBe(true);
    expect(all('known')[0].querySelector('a')!.getAttribute('href')).toContain('/markets/');
  });

  it('explains that the markets could not be read', () => {
    http
      .expectOne((request) => request.url.endsWith(LIST))
      .flush(null, { status: 503, statusText: 'Down' });
    answer('GET', WATCH, watch());
    expect(all('list-error')).toHaveLength(1);
    expect(all('off')).toHaveLength(0);
  });
});
