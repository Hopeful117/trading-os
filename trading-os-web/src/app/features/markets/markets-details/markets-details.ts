import { AsyncPipe } from '@angular/common';
import { Component, DestroyRef, inject, signal } from '@angular/core';
import { ActivatedRoute, RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  EMPTY,
  distinctUntilChanged,
  filter,
  map,
  Observable,
  of,
  shareReplay,
  switchMap,
  take,
  tap,
  throwError,
} from 'rxjs';

import { MarketDataStreamService } from '../../../core/services/market-data-stream.service';
import { MarketService } from '../../../core/services/market.service';
import { MarketStreamRequest } from '../../../core/models/market-stream-request';
import { MarketStreamType } from '../../../core/models/market-stream-type';
import { MarketChartComponent } from '../market-chart-component/market-chart-component';
import { OhlcInterval } from '../../../core/models/ohlc-interval';
import { MarketReadingPanel } from '../market-reading/market-reading';
import { OrderBookComponent } from '../order-book-component/order-book-component';
import { RecentTradesComponent } from '../recent-trades-component/recent-trades-component';
import {
  canReceiveOrder,
  marketOriginText,
  MarketResponse,
} from '../../../core/models/market-response';
import { OhlcEvent } from '../../../core/models/ohlc-event.model';
import { OrderBookSnapshot } from '../../../core/models/order-book-snapshot.model';
import { RecentTradesSnapshot } from '../../../core/models/recent-trades-snapshot.model';
import { TickerEvent } from '../../../core/models/ticker-event.model';
import {
  calculateMarketSpread,
  formatMarketPrice,
  marketPricePrecision,
} from '../../../core/utils/market-price';
import { dateTimeText, numberText } from '../../../core/utils/reading-text';
import { errorMessage } from '../../../core/utils/service-refusal';
import { keepLive } from '../../../core/utils/keep-live';
import { PriceAge } from '../../../shared/price-age/price-age';

@Component({
  selector: 'app-market-details',
  imports: [
    AsyncPipe,
    RouterLink,
    MarketChartComponent,
    MarketReadingPanel,
    OrderBookComponent,
    PriceAge,
    RecentTradesComponent,
  ],
  templateUrl: './markets-details.html',
  styleUrls: ['../../../shared/market-facts/market-facts.scss', './markets-details.scss'],
})
export class MarketDetail {
  readonly canReceiveOrder = canReceiveOrder;
  readonly dateTimeText = dateTimeText;
  readonly marketOriginText = marketOriginText;
  readonly marketRules = marketRules;
  readonly marketStateText = marketStateText;
  readonly isKnown = isKnown;
  readonly numberText = numberText;
  readonly supportsDepthAndTrades = supportsDepthAndTrades;
  readonly marketPricePrecision = marketPricePrecision;
  readonly formatMarketPrice = formatMarketPrice;
  readonly calculateMarketSpread = calculateMarketSpread;
  private readonly route = inject(ActivatedRoute);
  private readonly marketService = inject(MarketService);
  private readonly destroyRef = inject(DestroyRef);
  private readonly marketDataStreamService = inject(MarketDataStreamService);
  private readonly selectedTimeframeSubject = new BehaviorSubject<OhlcTimeframe>(
    OHLC_TIMEFRAMES[1],
  );
  private readonly selectedOrderBookDepthSubject = new BehaviorSubject<OrderBookDepth>(
    ORDER_BOOK_DEPTHS[0],
  );

  readonly selectedTimeframe$ = this.selectedTimeframeSubject.pipe(
    distinctUntilChanged((previous, current) => previous.minutes === current.minutes),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );

  private activeOhlcSubscription: ActiveOhlcSubscription | null = null;
  private activeOrderBookSubscription: ActiveOrderBookSubscription | null = null;
  private activeTickerSubscription: ActiveTickerSubscription | null = null;
  private activeRecentTradesSubscription: ActiveRecentTradesSubscription | null = null;

  private readonly tickerRequest: MarketStreamRequest = {
    type: MarketStreamType.TICKER,
    parameters: null,
  };
  private readonly recentTradesRequest: MarketStreamRequest = {
    type: MarketStreamType.TRADES,
    parameters: null,
  };

  readonly marketId$ = this.route.paramMap.pipe(
    map((params) => params.get('marketId')),
    filter((marketId): marketId is string => marketId !== null),
    distinctUntilChanged(),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );

  readonly marketError = signal<string | null>(null);

  readonly market$ = this.marketId$.pipe(
    switchMap((marketId) => {
      this.marketError.set(null);
      return this.marketService.findById(marketId).pipe(
        catchError((error: unknown) => {
          this.marketError.set(errorMessage(error, 'Ce marché n’a pas pu être lu.'));
          return EMPTY;
        }),
      );
    }),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );
  readonly ohlcIntervals = OHLC_TIMEFRAMES;
  readonly orderBookDepths = ORDER_BOOK_DEPTHS;
  readonly selectedOrderBookDepth$ = this.selectedOrderBookDepthSubject.pipe(
    distinctUntilChanged(),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );
  private readonly chartResetSubject = new BehaviorSubject<number>(0);

  readonly chartReset$ = this.chartResetSubject.asObservable();

  readonly tickerFailed = signal(false);
  readonly chartFailed = signal(false);
  readonly historyFailed = signal(false);
  readonly orderBookFailed = signal(false);
  readonly recentTradesFailed = signal(false);

  readonly ticker$ = this.market$.pipe(
    switchMap((market) => keepLive(() => this.openTicker(market), null)),
    tap((ticker) => this.tickerFailed.set(ticker === null)),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );

  constructor() {
    this.destroyRef.onDestroy(() => {
      const activeTicker = this.activeTickerSubscription;

      if (activeTicker !== null) {
        this.marketService.unsubscribe(activeTicker.marketId, this.tickerRequest).subscribe({
          error: (error) => {
            console.error('Unable to unsubscribe ticker stream', error);
          },
        });
      }

      const active = this.activeOhlcSubscription;

      if (active !== null) {
        this.marketService.unsubscribe(active.marketId, active.request).subscribe({
          error: (error) => {
            console.error('Unable to unsubscribe OHLC stream', error);
          },
        });
      }

      const activeOrderBook = this.activeOrderBookSubscription;

      if (activeOrderBook !== null) {
        this.marketService
          .unsubscribe(activeOrderBook.marketId, activeOrderBook.request)
          .subscribe({
            error: (error) => {
              console.error('Unable to unsubscribe order-book stream', error);
            },
          });
      }

      const activeRecentTrades = this.activeRecentTradesSubscription;

      if (activeRecentTrades !== null) {
        this.marketService
          .unsubscribe(activeRecentTrades.marketId, this.recentTradesRequest)
          .subscribe({
            error: (error) => {
              console.error('Unable to unsubscribe recent-trades stream', error);
            },
          });
      }
    });
  }
  selectOhlcInterval(timeframe: OhlcTimeframe): void {
    if (this.selectedTimeframeSubject.value.minutes === timeframe.minutes) {
      return;
    }

    this.selectedTimeframeSubject.next(timeframe);
  }

  selectOrderBookDepth(depth: OrderBookDepth): void {
    if (this.selectedOrderBookDepthSubject.value === depth) {
      return;
    }

    this.selectedOrderBookDepthSubject.next(depth);
  }
  /** The candles of an interruption never arrive in the live data, so the history is read again after it. */
  private readonly historyRequests = new BehaviorSubject<void>(undefined);

  readonly ohlcHistory$ = combineLatest([
    this.market$,
    this.selectedTimeframe$,
    this.historyRequests,
  ]).pipe(
    switchMap(([market, timeframe]) => {
      this.historyFailed.set(false);
      return this.marketService.findOhlcHistory(market.marketId, timeframe.interval, 200).pipe(
        catchError(() => {
          this.historyFailed.set(true);
          return of([]);
        }),
      );
    }),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );
  readonly ohlc$ = combineLatest([this.market$, this.selectedTimeframe$]).pipe(
    switchMap(([market, timeframe]) => {
      this.chartResetSubject.next(this.chartResetSubject.value + 1);
      let interrupted = false;

      return keepLive(
        () =>
          this.openOhlc(market, timeframe, () => {
            if (interrupted) this.historyRequests.next();
            interrupted = false;
          }),
        null,
      ).pipe(
        tap((candle) => {
          interrupted ||= candle === null;
          this.chartFailed.set(candle === null);
        }),
      );
    }),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );

  readonly orderBook$ = combineLatest([this.market$, this.selectedOrderBookDepth$]).pipe(
    switchMap(([market, depth]) =>
      supportsDepthAndTrades(market)
        ? keepLive(() => this.openOrderBook(market, depth), null).pipe(
            tap((orderBook) => this.orderBookFailed.set(orderBook === null)),
          )
        : of(null),
    ),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );

  readonly recentTrades$ = this.market$.pipe(
    switchMap((market) =>
      supportsDepthAndTrades(market)
        ? keepLive(() => this.openRecentTrades(market), null).pipe(
            tap((trades) => this.recentTradesFailed.set(trades === null)),
          )
        : of(null),
    ),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );

  private openTicker(market: MarketResponse): Observable<TickerEvent> {
    return this.unsubscribePrevious(this.activeTickerSubscription, this.tickerRequest).pipe(
      tap(() => (this.activeTickerSubscription = null)),
      switchMap(() => this.marketService.subscribe(market.marketId, this.tickerRequest)),
      tap(() => (this.activeTickerSubscription = { marketId: market.marketId })),
      switchMap(() => this.marketDataStreamService.streamTicker(market.symbol, market.marketId)),
    );
  }

  /** Waits for the ticker, whose acquisition the live candles share. */
  private openOhlc(
    market: MarketResponse,
    timeframe: OhlcTimeframe,
    opened: () => void,
  ): Observable<OhlcEvent> {
    const request: MarketStreamRequest = {
      type: MarketStreamType.OHLC,
      parameters: {
        interval: timeframe.minutes,
        depth: 0,
      },
    };
    const previous = this.activeOhlcSubscription;

    return this.ticker$.pipe(
      take(1),
      switchMap((ticker) =>
        ticker === null ? throwError(() => new Error('Ticker acquisition failed')) : of(ticker),
      ),
      switchMap(() => this.unsubscribePrevious(previous, previous?.request)),
      tap(() => (this.activeOhlcSubscription = null)),
      switchMap(() => this.marketService.subscribe(market.marketId, request)),
      tap(() => {
        this.activeOhlcSubscription = { marketId: market.marketId, request };
        opened();
      }),
      switchMap(() =>
        this.marketDataStreamService.streamOhlc(market.marketId, market.symbol, timeframe.minutes),
      ),
    );
  }

  private openOrderBook(
    market: MarketResponse,
    depth: OrderBookDepth,
  ): Observable<OrderBookSnapshot> {
    const request: MarketStreamRequest = {
      type: MarketStreamType.ORDER_BOOK,
      parameters: {
        interval: null,
        depth,
      },
    };
    const previous = this.activeOrderBookSubscription;

    return this.unsubscribePrevious(previous, previous?.request).pipe(
      tap(() => (this.activeOrderBookSubscription = null)),
      switchMap(() => this.marketService.subscribe(market.marketId, request)),
      tap(() => (this.activeOrderBookSubscription = { marketId: market.marketId, request })),
      switchMap(() =>
        this.marketDataStreamService.streamOrderBook(market.marketId, market.symbol, depth),
      ),
    );
  }

  private openRecentTrades(market: MarketResponse): Observable<RecentTradesSnapshot> {
    return this.unsubscribePrevious(
      this.activeRecentTradesSubscription,
      this.recentTradesRequest,
    ).pipe(
      tap(() => (this.activeRecentTradesSubscription = null)),
      switchMap(() => this.marketService.subscribe(market.marketId, this.recentTradesRequest)),
      tap(() => (this.activeRecentTradesSubscription = { marketId: market.marketId })),
      switchMap(() =>
        this.marketDataStreamService.streamRecentTrades(market.marketId, market.symbol),
      ),
    );
  }

  private unsubscribePrevious(
    previous: { marketId: string } | null,
    request: MarketStreamRequest | undefined,
  ): Observable<void> {
    if (previous === null || request === undefined) {
      return of(undefined);
    }
    return this.marketService.unsubscribe(previous.marketId, request).pipe(
      catchError((error) => {
        console.error(`Unable to unsubscribe previous ${request.type} stream`, error);
        return of(undefined);
      }),
    );
  }
}

const STATUSES: Record<string, string> = {
  OPEN: 'Marché ouvert',
  CLOSED: 'Marché fermé',
  HALTED: 'Marché suspendu',
};

const CLOSURE_REASONS: Record<string, string> = {
  WEEKEND: 'week-end',
  OUTSIDE_TRADING_HOURS: 'hors des heures d’ouverture',
  PROVIDER_UNAVAILABLE: 'le fournisseur ne répond pas',
};

/** The reason only when it adds something to the state. */
function marketStateText({ marketState }: MarketResponse): string {
  const status = STATUSES[marketState.tradingStatus] ?? 'État du marché inconnu';
  const reason = CLOSURE_REASONS[marketState.closureReason];
  return reason === undefined ? status : `${status} : ${reason}`;
}

/** A provider can leave out some values, whatever the model says. */
function isKnown(value: number | null | undefined): value is number {
  return value !== null && value !== undefined;
}

/** Only the rules that the provider gives. */
function marketRules({ marketConstraints: rules }: MarketResponse) {
  return [
    { name: 'Ordre minimum', value: rules?.minimumOrderSize },
    { name: 'Coût minimum', value: rules?.minimumCost },
    { name: 'Plus petit pas de prix', value: rules?.tickSize },
    { name: 'Décimales de la quantité', value: rules?.quantityPrecision },
    { name: 'Décimales du prix', value: rules?.pricePrecision },
  ].filter((rule) => isKnown(rule.value));
}

function supportsDepthAndTrades(market: { provider: string }): boolean {
  return market.provider === 'KRAKEN';
}

type OhlcTimeframe = (typeof OHLC_TIMEFRAMES)[number];

interface ActiveOhlcSubscription {
  marketId: string;
  request: MarketStreamRequest;
}

interface ActiveOrderBookSubscription {
  marketId: string;
  request: MarketStreamRequest;
}

interface ActiveTickerSubscription {
  marketId: string;
}

interface ActiveRecentTradesSubscription {
  marketId: string;
}

const OHLC_TIMEFRAMES = [
  {
    label: '1 min',
    minutes: 1,
    interval: OhlcInterval.ONE_MINUTE,
  },
  {
    label: '5 min',
    minutes: 5,
    interval: OhlcInterval.FIVE_MINUTES,
  },
  {
    label: '15 min',
    minutes: 15,
    interval: OhlcInterval.FIFTEEN_MINUTES,
  },
  {
    label: '30 min',
    minutes: 30,
    interval: OhlcInterval.THIRTY_MINUTES,
  },
  {
    label: '1 h',
    minutes: 60,
    interval: OhlcInterval.ONE_HOUR,
  },
  {
    label: '4 h',
    minutes: 240,
    interval: OhlcInterval.FOUR_HOURS,
  },
  {
    label: '1 j',
    minutes: 1440,
    interval: OhlcInterval.ONE_DAY,
  },
] as const;

const ORDER_BOOK_DEPTHS = [10, 25] as const;
type OrderBookDepth = (typeof ORDER_BOOK_DEPTHS)[number];
