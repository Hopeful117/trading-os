import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import { MarketThesisResponse } from '../../../core/models/market-thesis.model';
import { describeThesisReadiness } from './thesis-readiness.model';

/** Says in plain words why an opportunity cannot become a plan yet. */
@Component({
  selector: 'app-thesis-readiness',
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './thesis-readiness.html',
  styleUrl: './thesis-readiness.scss',
})
export class ThesisReadiness {
  readonly thesis = input.required<MarketThesisResponse>();
  readonly view = computed(() => describeThesisReadiness(this.thesis()));
}
