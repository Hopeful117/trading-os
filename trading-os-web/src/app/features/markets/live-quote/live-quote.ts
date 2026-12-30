import { AsyncPipe } from '@angular/common';
import { Component, inject, input } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { combineLatest, distinctUntilChanged, map, startWith, switchMap, timer } from 'rxjs';

import { TickerEvent } from '../../../core/models/ticker-event.model';
import { LivePriceService } from '../../../core/services/live-price.service';
import { ageText, numberText } from '../../../core/utils/reading-text';
import { CHECK_EVERY_MS, OLD_AFTER_SECONDS } from '../../../shared/price-age/price-age';

/** The live bid and ask of one line. An old, interrupted or missing price is never shown as live. */
@Component({
  selector: 'app-live-quote',
  imports: [AsyncPipe],
  template: `
    @if (quote$ | async; as quote) {
      @if (quote.price; as price) {
        <strong>{{ text(price.bid) }} / {{ text(price.ask) }}</strong>
        @if (quote.age > oldAfter) {
          <small class="old" data-testid="quote-old">Prix ancien, {{ ageText(quote.age) }}</small>
        } @else {
          <small data-testid="quote-live">vente / achat, en direct</small>
        }
      } @else if (quote.interrupted) {
        <small class="old" data-testid="quote-lost">Prix interrompu. Reconnexion en cours…</small>
      } @else {
        <small data-testid="quote-waiting">Prix en attente…</small>
      }
    }
  `,
  styles: `
    :host {
      display: grid;
      gap: 0.2rem;
      font-variant-numeric: tabular-nums;
    }
    small {
      color: #9fb0c8;
      font-size: 0.78rem;
    }
    small.old {
      color: #f2c67e;
    }
  `,
})
export class LiveQuote {
  readonly marketId = input.required<string>();
  readonly symbol = input.required<string>();
  /** Null until the market is known in detail. */
  readonly precision = input<number | null>(null);

  private readonly prices = inject(LivePriceService);

  /** The names change together or not at all, so a new list does not restart the price. */
  private readonly price$ = combineLatest([
    toObservable(this.marketId),
    toObservable(this.symbol),
  ]).pipe(
    distinctUntilChanged((before, after) => before[0] === after[0] && before[1] === after[1]),
    switchMap(([marketId, symbol]) =>
      this.prices.price(marketId, symbol).pipe(startWith(undefined)),
    ),
  );

  readonly quote$ = combineLatest([this.price$, timer(0, CHECK_EVERY_MS)]).pipe(
    map(([price]) => ({
      price: price ?? null,
      interrupted: price === null,
      age: price ? ageSeconds(price) : 0,
    })),
  );

  readonly oldAfter = OLD_AFTER_SECONDS;
  readonly ageText = ageText;

  text(value: number): string {
    const precision = this.precision();
    return precision === null ? numberText(value) : value.toFixed(precision);
  }
}

function ageSeconds(price: TickerEvent): number {
  return Math.max(0, Math.floor((Date.now() - Date.parse(price.occurredAt)) / 1000));
}
