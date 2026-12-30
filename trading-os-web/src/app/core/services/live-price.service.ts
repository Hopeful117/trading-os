import { inject, Injectable } from '@angular/core';
import { catchError, concatMap, defer, EMPTY, Observable, Subject, switchMap, tap } from 'rxjs';

import { MarketStreamRequest } from '../models/market-stream-request';
import { MarketStreamType } from '../models/market-stream-type';
import { TickerEvent } from '../models/ticker-event.model';
import { keepLive } from '../utils/keep-live';
import { MarketDataStreamService } from './market-data-stream.service';
import { MarketService } from './market.service';

const TICKER: MarketStreamRequest = { type: MarketStreamType.TICKER, parameters: null };

/** Live prices of several markets at once. The requests follow each other, for the request limit of cTrader. */
@Injectable({ providedIn: 'root' })
export class LivePriceService {
  private readonly markets = inject(MarketService);
  private readonly streams = inject(MarketDataStreamService);
  private readonly requests = new Subject<Observable<void>>();

  constructor() {
    this.requests.pipe(concatMap((request) => request)).subscribe();
  }

  /** Null when the price is interrupted. It comes back alone. */
  price(marketId: string, symbol: string): Observable<TickerEvent | null> {
    return keepLive(
      () =>
        this.acquire(marketId).pipe(switchMap(() => this.streams.streamTicker(symbol, marketId))),
      null,
    );
  }

  /** Market Data counts the subscribers, so each accepted request is given back once, even when it ends late. */
  private acquire(marketId: string): Observable<void> {
    return new Observable<void>((subscriber) => {
      let accepted = false;
      const release = () =>
        this.requests.next(
          defer(() => this.markets.unsubscribe(marketId, TICKER)).pipe(
            catchError((error: unknown) => {
              console.error('Unable to unsubscribe ticker stream', error);
              return EMPTY;
            }),
          ),
        );
      this.requests.next(
        defer(() => (subscriber.closed ? EMPTY : this.markets.subscribe(marketId, TICKER))).pipe(
          tap(() => {
            accepted = true;
            if (subscriber.closed) release();
            else subscriber.next();
          }),
          catchError((error: unknown) => {
            subscriber.error(error);
            return EMPTY;
          }),
        ),
      );
      return () => {
        if (accepted) release();
      };
    });
  }
}
