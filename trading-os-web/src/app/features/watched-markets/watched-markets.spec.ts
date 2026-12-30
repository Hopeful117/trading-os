import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { MarketResponse } from '../../core/models/market-response';
import { WatchedMarket, WatchedMarketList } from '../../core/models/watched-market.model';
import { WatchedMarketsPage } from './watched-markets';

const LIST = '/market-watch/markets';
const ACCOUNT = '/ctrader/markets';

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

describe('WatchedMarketsPage', () => {
  let fixture: ComponentFixture<WatchedMarketsPage>;
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      imports: [WatchedMarketsPage],
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(WatchedMarketsPage);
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

  function open(value: WatchedMarketList, catalogue: MarketResponse[] = []): void {
    answer('GET', LIST, value);
    answer('GET', '/v1/markets', catalogue);
  }

  function search(value: string): void {
    const input = all('search')[0] as HTMLInputElement;
    input.value = value;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function click(id: string, index = 0): void {
    all(id)[index].click();
    fixture.detectChanges();
  }

  it('shows each market with its last reading, and its problem in French', () => {
    open(
      list(
        watched('EUR/USD'),
        watched('XAU/USD', { lastProblem: 'OLD_OR_MISSING_DATA', lastFullReadingAt: null }),
        watched('USD/JPY', { lastProblem: 'NEW_PROBLEM' }),
      ),
    );

    expect(text()).toContain('3 sur 10');
    const [euro, gold, yen] = all('watched').map((block) => block.textContent);
    expect(euro).toContain('ses propres idées');
    expect(gold).toContain('peut-être fermé');
    expect(gold).toContain('Aucune lecture complète');
    expect(gold).not.toContain('ses propres idées');
    expect(yen).toContain('il n’a pas pu être lu');
    expect(text()).not.toContain('NEW_PROBLEM');
  });

  it('says that the watch is off without a market', () => {
    open(list());
    expect(all('off')).toHaveLength(1);
  });

  it('adds a known market with one click and follows its first reading', () => {
    open(list(watched('EUR/USD')), [
      market('EUR/USD'),
      market('GBP/USD'),
      market('GBP/USD', { marketId: 'spot', productType: 'SPOT' }),
      market('GBP/USD', { marketId: 'kraken', provider: 'KRAKEN' }),
    ]);
    search('gbpusd');
    expect(all('known')).toHaveLength(1);
    click('known');
    expect(all('remove')[0].hasAttribute('disabled')).toBe(true);

    const added = watched('GBP/USD', {
      addedAt: '2026-12-30T16:05:00Z',
      lastReadingAt: '2026-12-29T10:00:00Z',
    });
    answer('PUT', `${LIST}/id-GBP/USD`, list(watched('EUR/USD'), added));
    answer('GET', LIST, list(watched('EUR/USD'), added));
    expect(text()).toContain('Première lecture en cours');
    expect(text()).toContain('2 sur 10');

    vi.advanceTimersByTime(5_000);
    answer('GET', LIST, list(watched('EUR/USD'), watched('GBP/USD')));
    expect(text()).not.toContain('Première lecture en cours');
    vi.advanceTimersByTime(5_000);
    http.expectNone((request) => request.url.endsWith(LIST));
  });

  it('removes a market', () => {
    open(list(watched('EUR/USD')));
    click('remove');
    const request = http.expectOne((value) => value.method === 'DELETE');
    expect(request.request.params.get('symbol')).toBe('EUR/USD');
    request.flush(list());
    answer('GET', LIST, list());
    expect(all('off')).toHaveLength(1);
  });

  it('adds a market of the account only after its product type is confirmed', () => {
    open(list(watched('EUR/USD')));
    http.expectNone((request) => request.url.endsWith(ACCOUNT));
    search('yen');
    answer('GET', ACCOUNT, [
      { providerName: 'USDJPY', symbol: 'USD/JPY', description: 'US Dollar vs Yen' },
      { providerName: 'USDCHF', symbol: 'USD/CHF', description: null },
    ]);
    expect(all('other')).toHaveLength(1);

    click('other');
    http.expectNone((request) => request.method === 'POST');
    expect(all('confirm')[0].textContent).toContain('lecture seule');
    click('add-cfd');
    const request = http.expectOne((value) => value.method === 'POST');
    expect(request.request.body).toEqual({ providerName: 'USDJPY', productType: 'CFD' });
    request.flush(market('USD/JPY', { marketId: 'new' }));
    answer('PUT', `${LIST}/new`, list());
    answer('GET', LIST, list(watched('EUR/USD'), watched('USD/JPY')));
    expect(all('confirm')).toHaveLength(0);
    expect(text()).toContain('2 sur 10');
  });

  it('keeps the list and gives the reason when a change is refused', () => {
    open(list(watched('EUR/USD')), [market('GBP/USD')]);
    search('gbp');
    click('known');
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

  it('proposes no search when the list is full', () => {
    open(list(...Array.from({ length: 10 }, (_, index) => watched(`M${index}/USD`))));
    expect(all('full')).toHaveLength(1);
    expect(all('search')).toHaveLength(0);
  });

  it('explains that the markets could not be read', () => {
    http
      .expectOne((request) => request.url.endsWith(LIST))
      .flush(null, { status: 503, statusText: 'Down' });
    answer('GET', '/v1/markets', []);
    expect(all('list-error')).toHaveLength(1);
    expect(all('off')).toHaveLength(0);
  });
});
