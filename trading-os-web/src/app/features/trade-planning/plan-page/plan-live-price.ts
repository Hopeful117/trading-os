import { Component, computed, input } from '@angular/core';

import { MarketResponse } from '../../../core/models/market-response';
import { TickerEvent } from '../../../core/models/ticker-event.model';
import { TradePlanResponse } from '../../../core/models/trade-plan.model';
import { formatMarketPrice, marketPricePrecision } from '../../../core/utils/market-price';
import { PriceAge } from '../../../shared/price-age/price-age';

export interface LivePrice {
  market?: MarketResponse;
  /** Null until the first price. */
  ticker: TickerEvent | 'INTERRUPTED' | 'UNAVAILABLE' | null;
}

/** The price at which the order of a plan would leave now, and how far it is from the plan. */
@Component({
  selector: 'app-plan-live-price',
  imports: [PriceAge],
  template: `
    <section class="live-price" data-testid="plan-live-price">
      @if (ticker(); as value) {
        <p class="price">
          <span>{{ buying() ? 'Prix pour acheter (ask)' : 'Prix pour vendre (bid)' }}</span>
          <strong data-testid="plan-live-price-value">{{ text(price()) }}</strong>
        </p>
        <app-price-age [at]="value.occurredAt" />
        @if (gap(); as change) {
          <p class="gap" data-testid="plan-price-gap">{{ change }}</p>
        }
      } @else if (live()?.ticker === 'INTERRUPTED') {
        <p role="status" data-testid="live-price-interrupted">
          Les prix en direct sont interrompus. Reconnexion automatique en cours…
        </p>
      } @else if (live()?.ticker === 'UNAVAILABLE') {
        <p role="status" data-testid="live-price-unavailable">
          Le prix en direct de ce marché n’est pas disponible.
        </p>
      } @else {
        <p>En attente du prix en direct…</p>
      }
    </section>
  `,
  styleUrl: './plan-live-price.scss',
})
export class PlanLivePrice {
  readonly plan = input.required<TradePlanResponse>();
  readonly live = input.required<LivePrice | null>();
  readonly referencePrice = input<string | null | undefined>(null);

  readonly buying = computed(() => this.plan().direction === 'LONG');
  readonly ticker = computed(() => {
    const ticker = this.live()?.ticker;
    return ticker && typeof ticker === 'object' ? ticker : null;
  });
  /** A purchase is made at the ask, a sale at the bid. */
  readonly price = computed(() => (this.buying() ? this.ticker()?.ask : this.ticker()?.bid));

  readonly gap = computed(() => {
    const price = this.price();
    const reference = Number(this.referencePrice() ?? NaN);
    if (price === undefined || price === null || !(reference > 0)) return null;
    const known = `Prix du plan : ${this.text(reference)}`;
    const change = this.text(Math.abs(price - reference));
    if (Number(change) === 0) return `${known}. Le prix n’a pas bougé.`;
    const better = this.buying() ? price < reference : price > reference;
    return `${known}. Écart : ${change}, ${better ? 'en votre faveur' : 'en votre défaveur'}.`;
  });

  text(value: number | null | undefined): string {
    return formatMarketPrice(value, marketPricePrecision(this.live()?.market));
  }
}
