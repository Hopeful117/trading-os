import { TestBed } from '@angular/core/testing';
import { of, Subject, throwError } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { TickerEvent } from '../models/ticker-event.model';
import { LivePriceService } from './live-price.service';
import { MarketDataStreamService } from './market-data-stream.service';
import { MarketService } from './market.service';

describe('LivePriceService', () => {
  let accepted: Record<string, Subject<void>>;
  let sockets: Subject<TickerEvent>[];
  let markets: { subscribe: ReturnType<typeof vi.fn>; unsubscribe: ReturnType<typeof vi.fn> };
  let service: LivePriceService;

  const accept = (id: string) => {
    accepted[id].next();
    accepted[id].complete();
  };

  beforeEach(() => {
    vi.useFakeTimers();
    accepted = {};
    sockets = [];
    markets = {
      subscribe: vi.fn((id: string) => (accepted[id] = new Subject<void>())),
      unsubscribe: vi.fn(() => of(undefined)),
    };
    const streams = {
      streamTicker: vi.fn(() => {
        sockets.push(new Subject<TickerEvent>());
        return sockets.at(-1)!;
      }),
    };
    TestBed.configureTestingModule({
      providers: [
        { provide: MarketService, useValue: markets },
        { provide: MarketDataStreamService, useValue: streams },
      ],
    });
    service = TestBed.inject(LivePriceService);
  });

  afterEach(() => vi.useRealTimers());

  it('asks for one market after the other', () => {
    service.price('a', 'A').subscribe();
    service.price('b', 'B').subscribe();
    expect(markets.subscribe).toHaveBeenCalledTimes(1);
    accept('a');
    expect(markets.subscribe).toHaveBeenCalledTimes(2);
  });

  it('gives an accepted request back once, when the page leaves', () => {
    const page = service.price('a', 'A').subscribe();
    accept('a');
    page.unsubscribe();
    expect(markets.unsubscribe).toHaveBeenCalledTimes(1);
  });

  it('gives back a request accepted after the page has left, and skips one not sent yet', () => {
    const first = service.price('a', 'A').subscribe();
    const second = service.price('b', 'B').subscribe();
    first.unsubscribe();
    second.unsubscribe();
    expect(markets.unsubscribe).not.toHaveBeenCalled();
    accept('a');
    expect(markets.unsubscribe).toHaveBeenCalledTimes(1);
    expect(markets.unsubscribe.mock.calls[0][0]).toBe('a');
    expect(markets.subscribe).toHaveBeenCalledTimes(1);
  });

  it('says that a price is interrupted, gives the request back, then asks again', () => {
    const seen: unknown[] = [];
    service.price('a', 'A').subscribe((price) => seen.push(price));
    accept('a');
    sockets[0].next({ bid: 1 } as TickerEvent);
    sockets[0].error(new Error('closed'));
    expect(seen).toEqual([{ bid: 1 }, null]);
    vi.advanceTimersByTime(5_000);
    accept('a');
    expect(markets.unsubscribe).toHaveBeenCalledTimes(1);
    expect(markets.subscribe).toHaveBeenCalledTimes(2);
    expect(sockets).toHaveLength(2);
  });

  it('does not block the other markets when one is refused', () => {
    markets.subscribe.mockReturnValueOnce(throwError(() => new Error('refused')));
    const seen: unknown[] = [];
    service.price('a', 'A').subscribe((price) => seen.push(price));
    service.price('b', 'B').subscribe();
    expect(seen).toEqual([null]);
    expect(markets.subscribe).toHaveBeenLastCalledWith('b', expect.anything());
    expect(markets.unsubscribe).not.toHaveBeenCalled();
  });
});
