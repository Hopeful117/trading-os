import { Component, input } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { convertToParamMap, ActivatedRoute } from '@angular/router';
import { NEVER, of, Subject, ReplaySubject, throwError } from 'rxjs';

import { MarketDataStreamService } from '../../../core/services/market-data-stream.service';
import { MarketService } from '../../../core/services/market.service';
import { MarketDetail } from './markets-details';
import { MarketReadingPanel } from '../market-reading/market-reading';
import { MarketChartComponent } from '../market-chart-component/market-chart-component';
import { OrderBookComponent } from '../order-book-component/order-book-component';
import { RecentTradesComponent } from '../recent-trades-component/recent-trades-component';
import { MarketResponse } from '../../../core/models/market-response';
import { OhlcInterval } from '../../../core/models/ohlc-interval';

@Component({ selector: 'app-market-chart', template: '', standalone: true })
class MockMarketChartComponent {
  history = input([]);
  liveCandle = input(null);
  resetKey = input(0);
  precision = input(8);
}

@Component({ selector: 'app-order-book', template: '', standalone: true })
class MockOrderBookComponent {
  snapshot = input<any>(null);
}

@Component({ selector: 'app-recent-trades', template: '', standalone: true })
class MockRecentTradesComponent {
  snapshot = input<any>(null);
}

@Component({ selector: 'app-market-reading', template: '', standalone: true })
class MockMarketReadingPanel {
  marketId = input('');
}

describe('MarketsDetails', () => {
  let component: MarketDetail;
  let fixture: ComponentFixture<MarketDetail>;
  let paramMapSubject: Subject<any>;
  let marketServiceMock: any;
  let streamServiceMock: any;

  const mockMarket: MarketResponse = {
    marketId: 'mkt-1',
    provider: 'KRAKEN',
    symbol: 'BTC/USD',
    baseAsset: 'BTC',
    quoteAsset: 'USD',
    productType: 'SPOT',
    marketState: {
      tradingStatus: 'OPEN',
      tradable: true,
      closureReason: '',
      lastUpdated: '2025-01-01T00:00:00Z',
    },
    marketConstraints: {
      minimumOrderSize: 0.0001,
      minimumCost: 5,
      tickSize: 0.01,
      quantityPrecision: 8,
      pricePrecision: 2,
    },
  };

  function createActivatedRoute(marketId: string | null) {
    paramMapSubject = new ReplaySubject(1);
    paramMapSubject.next(convertToParamMap(marketId ? { marketId } : {}));
    return { paramMap: paramMapSubject.asObservable() };
  }

  function createMarketService(overrides: Partial<typeof marketServiceMock> = {}) {
    return {
      findById: vi.fn().mockReturnValue(of(mockMarket)),
      subscribe: vi.fn().mockReturnValue(of(undefined)),
      unsubscribe: vi.fn().mockReturnValue(of(undefined)),
      findOhlcHistory: vi.fn().mockReturnValue(of([])),
      ...overrides,
    };
  }

  function createStreamService(overrides: Partial<typeof streamServiceMock> = {}) {
    return {
      streamTicker: vi.fn().mockReturnValue(NEVER),
      streamOhlc: vi.fn().mockReturnValue(NEVER),
      streamOrderBook: vi.fn().mockReturnValue(NEVER),
      streamRecentTrades: vi.fn().mockReturnValue(NEVER),
      ...overrides,
    };
  }

  async function setup(
    marketId: string | null = 'mkt-1',
    streamOverrides: Partial<typeof streamServiceMock> = {},
  ) {
    marketServiceMock = createMarketService();
    streamServiceMock = createStreamService(streamOverrides);

    await TestBed.configureTestingModule({
      imports: [
        MockMarketChartComponent,
        MockOrderBookComponent,
        MockRecentTradesComponent,
        MarketDetail,
      ],
      providers: [
        { provide: ActivatedRoute, useValue: createActivatedRoute(marketId) },
        { provide: MarketService, useValue: marketServiceMock },
        { provide: MarketDataStreamService, useValue: streamServiceMock },
      ],
    })
      .overrideComponent(MarketDetail, {
        remove: {
          imports: [
            MarketChartComponent,
            MarketReadingPanel,
            OrderBookComponent,
            RecentTradesComponent,
          ],
        },
        add: {
          imports: [
            MockMarketChartComponent,
            MockMarketReadingPanel,
            MockOrderBookComponent,
            MockRecentTradesComponent,
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(MarketDetail);
    component = fixture.componentInstance;
    await fixture.whenStable();
  }

  it('should create', async () => {
    await setup();
    expect(component).toBeTruthy();
  });

  it('should load market on init when marketId is present', async () => {
    await setup('mkt-1');
    let market: MarketResponse | undefined;
    component.market$.subscribe((m) => (market = m));

    expect(marketServiceMock.findById).toHaveBeenCalledWith('mkt-1');
    expect(market).toEqual(mockMarket);
  });

  it('offers a market-first Decision Workspace link without an account', async () => {
    await setup('mkt-1');

    const link = fixture.nativeElement.querySelector(
      '[data-testid="decision-workspace-link"]',
    ) as HTMLAnchorElement;

    expect(link.getAttribute('href')).toContain('/decision-workspace');
    expect(link.getAttribute('href')).toContain('marketId=mkt-1');
    expect(link.getAttribute('href')).not.toContain('accountId=');
  });

  it('offers a plan only with a complete contract, and shows only the known rules', async () => {
    const cfd = {
      ...mockMarket,
      provider: 'CTRADER',
      productType: 'CFD',
      contractMultiplier: 1,
      contractSourceId: 'source',
      contractSourceVersion: 1,
      contractObservedAt: '2026-12-30T00:00:00Z',
      marketConstraints: { ...mockMarket.marketConstraints, minimumCost: null },
      marketState: { ...mockMarket.marketState, tradingStatus: 'CLOSED', closureReason: 'WEEKEND' },
    } as unknown as MarketResponse;
    const plan = () => fixture.nativeElement.querySelector('[data-testid="plan-link"]');
    await setup('mkt-1');
    expect(plan()).toBeNull();

    marketServiceMock.findById.mockReturnValue(of(cfd));
    paramMapSubject.next(convertToParamMap({ marketId: 'mkt-2' }));
    fixture.detectChanges();
    expect(plan().getAttribute('href')).toBe('/trade-planning/manual?marketId=mkt-1');
    expect(fixture.nativeElement.textContent).toContain('Marché fermé : week-end');
    expect(fixture.nativeElement.textContent).toContain('Ordre minimum');
    expect(fixture.nativeElement.textContent).not.toContain('Coût minimum');
  });

  it('should not call findById when no marketId in route', async () => {
    await setup(null);
    expect(marketServiceMock.findById).not.toHaveBeenCalled();
  });

  it('does not request unsupported depth and trade streams for cTrader markets', async () => {
    marketServiceMock = createMarketService({
      findById: vi.fn().mockReturnValue(of({ ...mockMarket, provider: 'CTRADER' })),
    });
    streamServiceMock = createStreamService();

    await TestBed.configureTestingModule({
      imports: [
        MockMarketChartComponent,
        MockOrderBookComponent,
        MockRecentTradesComponent,
        MarketDetail,
      ],
      providers: [
        { provide: ActivatedRoute, useValue: createActivatedRoute('mkt-1') },
        { provide: MarketService, useValue: marketServiceMock },
        { provide: MarketDataStreamService, useValue: streamServiceMock },
      ],
    })
      .overrideComponent(MarketDetail, {
        remove: {
          imports: [
            MarketChartComponent,
            MarketReadingPanel,
            OrderBookComponent,
            RecentTradesComponent,
          ],
        },
        add: {
          imports: [
            MockMarketChartComponent,
            MockMarketReadingPanel,
            MockOrderBookComponent,
            MockRecentTradesComponent,
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(MarketDetail);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(marketServiceMock.subscribe).not.toHaveBeenCalledWith(
      'mkt-1',
      expect.objectContaining({ type: 'ORDER_BOOK' }),
    );
    expect(marketServiceMock.subscribe).not.toHaveBeenCalledWith(
      'mkt-1',
      expect.objectContaining({ type: 'TRADES' }),
    );
    expect(streamServiceMock.streamOrderBook).not.toHaveBeenCalled();
    expect(streamServiceMock.streamRecentTrades).not.toHaveBeenCalled();
    for (const id of ['order-book', 'recent-trades']) {
      expect(fixture.nativeElement.querySelector(`[data-testid="${id}"]`), id).toBeNull();
    }
  });

  describe('timeframe selection', () => {
    it('should default to 5m timeframe (index 1)', async () => {
      await setup();
      let selected: any;
      component.selectedTimeframe$.subscribe((tf) => (selected = tf));
      expect(selected.label).toBe('5 min');
      expect(selected.minutes).toBe(5);
    });

    it('should update state when selecting a different timeframe', async () => {
      await setup();
      let selected: any;
      component.selectedTimeframe$.subscribe((tf) => (selected = tf));

      const oneHourTimeframe = component.ohlcIntervals.find((t) => t.minutes === 60)!;
      component.selectOhlcInterval(oneHourTimeframe);

      expect(selected.minutes).toBe(60);
      expect(selected.label).toBe('1 h');
    });

    it('should ignore selecting the same timeframe', async () => {
      await setup();
      const defaultTimeframe = component.ohlcIntervals[1];

      component.selectOhlcInterval(defaultTimeframe);

      let selected: any;
      component.selectedTimeframe$.subscribe((tf) => (selected = tf));
      expect(selected.minutes).toBe(5);
    });

    it('should emit chartReset$ when timeframe changes', async () => {
      await setup();
      const emissions: number[] = [];
      component.chartReset$.subscribe((v) => emissions.push(v));

      component.ohlc$.subscribe();
      await fixture.whenStable();

      const oneHourTimeframe = component.ohlcIntervals.find((t) => t.minutes === 60)!;
      component.selectOhlcInterval(oneHourTimeframe);
      await fixture.whenStable();

      expect(emissions.length).toBeGreaterThan(0);
    });

    it('should expose all timeframe options', async () => {
      await setup();
      expect(component.ohlcIntervals.length).toBe(7);
      expect(component.ohlcIntervals.map((t) => t.label)).toEqual([
        '1 min',
        '5 min',
        '15 min',
        '30 min',
        '1 h',
        '4 h',
        '1 j',
      ]);
    });
  });

  describe('order book depth selection', () => {
    it('should default to depth 10', async () => {
      await setup();
      let selected: number | undefined;
      component.selectedOrderBookDepth$.subscribe((d) => (selected = d));
      expect(selected).toBe(10);
    });

    it('should update state when selecting a different depth', async () => {
      await setup();
      let selected: number | undefined;
      component.selectedOrderBookDepth$.subscribe((d) => (selected = d));

      component.selectOrderBookDepth(25);

      expect(selected).toBe(25);
    });

    it('should ignore selecting the same depth', async () => {
      await setup();
      const emissions: number[] = [];
      component.selectedOrderBookDepth$.subscribe((d) => emissions.push(d));

      component.selectOrderBookDepth(10);

      expect(emissions.length).toBe(1);
    });

    it('should expose available depth options', async () => {
      await setup();
      expect(component.orderBookDepths).toEqual([10, 25]);
    });
  });

  describe('cleanup on destroy', () => {
    it('should unsubscribe ticker on destroy when active', async () => {
      await setup('mkt-1');
      let market: any;
      component.market$.subscribe((m) => (market = m));
      await fixture.whenStable();

      (component as any).activeTickerSubscription = { marketId: 'mkt-1' };

      fixture.destroy();

      expect(marketServiceMock.unsubscribe).toHaveBeenCalledWith(
        'mkt-1',
        expect.objectContaining({ type: 'TICKER' }),
      );
    });

    it('should unsubscribe ohlc on destroy when active', async () => {
      await setup('mkt-1');
      let market: any;
      component.market$.subscribe((m) => (market = m));
      await fixture.whenStable();

      (component as any).activeOhlcSubscription = {
        marketId: 'mkt-1',
        request: { type: 'OHLC', parameters: { interval: 5, depth: 0 } },
      };

      fixture.destroy();

      expect(marketServiceMock.unsubscribe).toHaveBeenCalledWith(
        'mkt-1',
        expect.objectContaining({ type: 'OHLC' }),
      );
    });

    it('should unsubscribe order book on destroy when active', async () => {
      await setup('mkt-1');
      let market: any;
      component.market$.subscribe((m) => (market = m));
      await fixture.whenStable();

      (component as any).activeOrderBookSubscription = {
        marketId: 'mkt-1',
        request: { type: 'ORDER_BOOK', parameters: { interval: null, depth: 10 } },
      };

      fixture.destroy();

      expect(marketServiceMock.unsubscribe).toHaveBeenCalledWith(
        'mkt-1',
        expect.objectContaining({ type: 'ORDER_BOOK' }),
      );
    });

    it('should unsubscribe recent trades on destroy when active', async () => {
      await setup('mkt-1');
      let market: any;
      component.market$.subscribe((m) => (market = m));
      await fixture.whenStable();

      (component as any).activeRecentTradesSubscription = { marketId: 'mkt-1' };

      fixture.destroy();

      expect(marketServiceMock.unsubscribe).toHaveBeenCalledWith(
        'mkt-1',
        expect.objectContaining({ type: 'TRADES' }),
      );
    });

    it('should not attempt unsubscribe when no active subscriptions', async () => {
      await setup(null);
      fixture.destroy();

      expect(marketServiceMock.unsubscribe).not.toHaveBeenCalled();
    });
  });

  describe('stream subscriptions', () => {
    it('should subscribe to market streams on market load', async () => {
      await setup('mkt-1');
      let market: any;
      component.market$.subscribe((m) => (market = m));
      await fixture.whenStable();

      expect(marketServiceMock.subscribe).toHaveBeenCalledWith(
        'mkt-1',
        expect.objectContaining({ type: 'TICKER' }),
      );
      expect(streamServiceMock.streamTicker).toHaveBeenCalledWith('BTC/USD', 'mkt-1');
    });

    it('waits for the shared ticker acquisition before starting live OHLC', async () => {
      const ticker = new ReplaySubject<any>(1);
      await setup('mkt-1', { streamTicker: vi.fn().mockReturnValue(ticker.asObservable()) });

      expect(streamServiceMock.streamOhlc).not.toHaveBeenCalled();

      ticker.next({
        marketId: 'mkt-1',
        provider: 'CTRADER',
        symbol: 'BTC/USD',
        streamType: 'TICKER',
        bid: 100,
        ask: 101,
        last: 100.5,
        volume: null,
        occurredAt: new Date().toISOString(),
      });
      await fixture.whenStable();

      expect(streamServiceMock.streamOhlc).toHaveBeenCalledWith('mkt-1', 'BTC/USD', 5);
    });

    it('says which live data cannot be read', async () => {
      const down = () => vi.fn().mockReturnValue(throwError(() => new Error('down')));
      await setup('mkt-1', {
        streamTicker: down(),
        streamOrderBook: down(),
        streamRecentTrades: down(),
      });
      fixture.detectChanges();

      for (const id of ['ticker', 'chart-stream', 'order-book', 'recent-trades']) {
        expect(
          fixture.nativeElement.querySelector(`[data-testid="${id}-unavailable"]`),
          id,
        ).not.toBeNull();
      }
    });

    it('does not wait indefinitely when ticker acquisition fails', async () => {
      await setup('mkt-1', {
        streamTicker: vi.fn().mockReturnValue(throwError(() => new Error('ticker failed'))),
      });

      let ticker: any = 'pending';
      let ohlc: any = 'pending';
      component.ticker$.subscribe((value) => (ticker = value));
      component.ohlc$.subscribe((value) => (ohlc = value));
      await fixture.whenStable();

      expect(ticker).toBeNull();
      expect(ohlc).toBeNull();
      expect(streamServiceMock.streamOhlc).not.toHaveBeenCalled();
    });

    it('removes the price of a closed connection, then opens it again', async () => {
      try {
        const price = (bid: number) => ({
          bid,
          ask: bid + 0.00002,
          last: null,
          volume: null,
          occurredAt: new Date().toISOString(),
        });
        const sockets: Subject<any>[] = [];
        const candles: Subject<any>[] = [];
        const open = (list: Subject<any>[]) =>
          vi.fn(() => {
            list.push(new Subject());
            return list.at(-1);
          });
        await setup('mkt-1', { streamTicker: open(sockets), streamOhlc: open(candles) });
        vi.useFakeTimers();
        const text = () => {
          fixture.detectChanges();
          return fixture.nativeElement.textContent as string;
        };
        text();
        sockets[0].next(price(106.27));
        expect(text()).toContain('106.27');
        expect(fixture.nativeElement.querySelector('[data-testid="last-price"]')).toBeNull();
        expect(marketServiceMock.findOhlcHistory).toHaveBeenCalledTimes(1);

        // An installation closes every connection.
        sockets[0].error(new Error('closed'));
        candles[0].error(new Error('closed'));
        expect(text()).not.toContain('106.27');
        expect(text()).toContain('Reconnexion automatique');

        vi.advanceTimersByTime(5_000);
        sockets[1].next(price(106.07));
        vi.advanceTimersByTime(10_000);
        expect(text()).toContain('106.07');
        expect(text()).not.toContain('Les prix en direct sont interrompus');
        // The service that restarted has forgotten the request.
        const tickers = marketServiceMock.subscribe.mock.calls.filter(
          ([, request]: any) => request.type === 'TICKER',
        );
        expect(tickers).toHaveLength(2);
        expect(candles).toHaveLength(2);
        expect(marketServiceMock.findOhlcHistory).toHaveBeenCalledTimes(2);
      } finally {
        fixture.destroy();
        vi.useRealTimers();
      }
    });

    it('should call findOhlcHistory with market and timeframe', async () => {
      await setup('mkt-1');
      component.ohlcHistory$.subscribe();
      await fixture.whenStable();

      expect(marketServiceMock.findOhlcHistory).toHaveBeenCalledWith(
        'mkt-1',
        OhlcInterval.FIVE_MINUTES,
        200,
      );
    });
  });
});
