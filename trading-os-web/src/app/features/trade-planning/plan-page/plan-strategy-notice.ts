import { AsyncPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, input } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { catchError, map, of, switchMap } from 'rxjs';

import { OpportunityStrategy } from '../../../core/models/opportunity.model';
import { OpportunityService } from '../../../core/services/opportunity.service';
import { StrategyNotice } from '../../../shared/strategy-notice/strategy-notice';

type StrategyView = { strategy: OpportunityStrategy | null };

/** Strategy of the opportunity behind a plan. When it cannot be read, it is shown as unknown. */
@Component({
  selector: 'app-plan-strategy-notice',
  imports: [AsyncPipe, StrategyNotice],
  template: `
    @if (view$ | async; as view) {
      <app-strategy-notice [strategy]="view.strategy" />
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlanStrategyNotice {
  private readonly opportunityService = inject(OpportunityService);

  readonly opportunityId = input.required<string | null>();

  readonly view$ = toObservable(this.opportunityId).pipe(
    switchMap((id) =>
      id === null
        ? of<StrategyView>({ strategy: null })
        : this.opportunityService.findById(id).pipe(
            map((opportunity): StrategyView => ({ strategy: opportunity.strategy ?? null })),
            catchError(() => of<StrategyView>({ strategy: null })),
          ),
    ),
  );
}
