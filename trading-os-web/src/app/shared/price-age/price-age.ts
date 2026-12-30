import { Component, computed, input } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { map, timer } from 'rxjs';

import { ageText, dateTimeText } from '../../core/utils/reading-text';

export const OLD_AFTER_SECONDS = 60;
export const CHECK_EVERY_MS = 5_000;

/** Says when a live price was observed, and warns when it is old, even if nothing new arrives. */
@Component({
  selector: 'app-price-age',
  template: `
    @if (old()) {
      <p class="price-age price-age--old" role="alert" data-testid="price-old">
        Prix ancien : {{ time() }}, {{ age() }}. Ne vous en servez pas comme prix actuel.
      </p>
    } @else {
      <p class="price-age" data-testid="price-time">Prix du {{ time() }}</p>
    }
  `,
  styles: `
    .price-age {
      margin: 0 0 0.75rem;
      color: #94a3b8;
      font-size: 0.88rem;
    }
    .price-age--old {
      color: #f2c67e;
      font-weight: 600;
    }
  `,
})
export class PriceAge {
  readonly at = input.required<string>();

  private readonly now = toSignal(timer(0, CHECK_EVERY_MS).pipe(map(() => Date.now())), {
    initialValue: Date.now(),
  });
  private readonly seconds = computed(() =>
    Math.max(0, Math.floor((this.now() - Date.parse(this.at())) / 1000)),
  );

  readonly old = computed(() => this.seconds() > OLD_AFTER_SECONDS);
  readonly age = computed(() => ageText(this.seconds()));
  readonly time = computed(() => dateTimeText(this.at()));
}
