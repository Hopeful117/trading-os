import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { OpportunityStrategy } from '../../core/models/opportunity.model';

/** The bootstrap strategy matches on any price change. */
const ANY_PRICE_CHANGE_STRATEGY_ID = '0a10c7e2-9d1e-4f5a-b6c8-123456789001';

/** Says whether the value of a strategy is proven. Anything unreadable is shown as unknown. */
@Component({
  selector: 'app-strategy-notice',
  templateUrl: './strategy-notice.html',
  styleUrl: './strategy-notice.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StrategyNotice {
  readonly strategy = input<OpportunityStrategy | null | undefined>(null);
  /** Shows only the label, for a list. */
  readonly compact = input(false);

  readonly state = computed(() => {
    const status = this.strategy()?.validationStatus;
    return status === 'VALIDATED' || status === 'UNVALIDATED' ? status : 'UNKNOWN';
  });

  readonly label = computed(() => {
    switch (this.state()) {
      case 'VALIDATED':
        return 'Stratégie validée';
      case 'UNVALIDATED':
        return 'Stratégie non validée';
      default:
        return 'Validation de la stratégie inconnue';
    }
  });

  readonly reactsToAnyPriceChange = computed(
    () => this.strategy()?.strategyId === ANY_PRICE_CHANGE_STRATEGY_ID,
  );
}
