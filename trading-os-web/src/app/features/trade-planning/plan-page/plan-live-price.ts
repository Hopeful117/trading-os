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

/** A purchase is made at the ask, a sale at the bid. */
function orderPrice(plan: TradePlanResponse, live: LivePrice | null): number | null {
  const ticker = live?.ticker;
  if (!ticker || typeof ticker !== 'object') return null;
  return (plan.direction === 'LONG' ? ticker.ask : ticker.bid) ?? null;
}

/** Whether the live price passed the plan's limit. The service checks it again before the order. */
export function beyondEntryPriceLimit(plan: TradePlanResponse, live: LivePrice | null): boolean {
  const price = orderPrice(plan, live);
  const limit = plan.entryPriceLimit;
  if (price === null || limit === null || limit === undefined) return false;
  return plan.direction === 'LONG' ? price > limit : price < limit;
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
      @if (expected(); as text) {
        <p data-testid="plan-expected-levels">{{ text }}</p>
      }
      @if (limit(); as text) {
        <p class="limit" [class.beyond]="beyondLimit()" data-testid="plan-price-limit">
          {{ text }}
        </p>
      }
    </section>
  `,
  styleUrl: './plan-live-price.scss',
})
export class PlanLivePrice {
  readonly plan = input.required<TradePlanResponse>();
  readonly live = input.required<LivePrice | null>();
  readonly referencePrice = input<string | null | undefined>(null);
  /** The broker keeps the distances of the stop and the target, not their levels. */
  readonly keepsDistances = input<boolean | null>(false);

  readonly buying = computed(() => this.plan().direction === 'LONG');
  readonly ticker = computed(() => {
    const ticker = this.live()?.ticker;
    return ticker && typeof ticker === 'object' ? ticker : null;
  });
  readonly price = computed(() => orderPrice(this.plan(), this.live()));
  readonly beyondLimit = computed(() => beyondEntryPriceLimit(this.plan(), this.live()));
  readonly limit = computed(() => {
    const limit = this.plan().entryPriceLimit;
    if (limit === null || limit === undefined) return null;
    const known = `Prix limite d’entrée : ${this.text(limit)}`;
    const price = this.price();
    if (price === null) return `${known}.`;
    const distance = this.text(Math.abs(price - limit));
    return this.beyondLimit()
      ? `${known}, dépassé de ${distance}. Trading OS refuserait cet ordre.`
      : `${known}. Reste ${distance} avant la limite.`;
  });

  /** The levels an order at market would get if it were executed at the live price. */
  readonly expected = computed(() => {
    const plan = this.plan();
    const price = this.price();
    const reference = plan.referencePrice;
    if (!this.keepsDistances() || plan.entryType !== 'MARKET' || price === null || !reference) {
      return null;
    }
    const level = (planned: number) =>
      `${this.text(planned + price - reference)} (plan : ${this.text(planned)})`;
    const target = plan.takeProfits[0];
    return (
      `À ce prix, stop attendu : ${level(plan.stopLoss)}` +
      `${target === undefined ? '' : `, objectif attendu : ${level(target)}`}. ` +
      'Le broker garde la distance du plan, pas le niveau.'
    );
  });

  readonly gap = computed(() => {
    const price = this.price();
    const reference = Number(this.referencePrice() ?? NaN);
    if (price === null || !(reference > 0)) return null;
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
