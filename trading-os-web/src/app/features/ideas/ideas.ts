import { AsyncPipe, NgTemplateOutlet } from '@angular/common';
import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { combineLatest, map, shareReplay, Subject, timer } from 'rxjs';

import {
  AnnouncedLevels,
  CheckedIdea,
  IdeaLook,
  IdeaRule,
  IdeaSummary,
} from '../../core/models/idea.model';
import { IdeaService } from '../../core/services/idea.service';
import {
  contextTexts,
  noIdeaText,
  outcomeText,
  resultInRText,
  ruleText,
  tradeDirectionText,
} from '../../core/utils/idea-text';
import { readAgain } from '../../core/utils/reading-state';
import { dateTimeText, numberText } from '../../core/utils/reading-text';
import { RangeForecasts } from './range-forecasts';

const CLOCK_MILLISECONDS = 15_000;

/** Shows the ideas of Market Intelligence and what they gave (Story 0314). It calculates and sends nothing. */
@Component({
  selector: 'app-ideas',
  imports: [AsyncPipe, NgTemplateOutlet, RangeForecasts, RouterLink],
  templateUrl: './ideas.html',
  styleUrls: ['../../shared/market-facts/market-facts.scss', './ideas.scss'],
})
export class IdeasPage {
  private readonly service = inject(IdeaService);

  readonly requests$ = new Subject<void>();
  /** The clock hides the levels of a finished candle on a page that stays open. */
  readonly viewModel$ = combineLatest({
    proposed: readAgain(
      () => this.service.proposed(),
      this.requests$,
      'Les idées de Market Intelligence n’ont pas pu être lues.',
    ),
    checked: readAgain(
      () => this.service.checked(),
      this.requests$,
      'Vos idées et celles de Claude n’ont pas pu être lues.',
    ),
    now: timer(0, CLOCK_MILLISECONDS).pipe(map(() => Date.now())),
  }).pipe(shareReplay({ bufferSize: 1, refCount: true }));

  readonly contextTexts = contextTexts;
  readonly dateTimeText = dateTimeText;
  readonly directionText = tradeDirectionText;
  readonly noIdeaText = noIdeaText;
  readonly numberText = numberText;
  readonly outcomeText = outcomeText;
  readonly resultInRText = resultInRText;
  readonly ruleText = ruleText;

  /** An open idea is shown instead of the last look at its market. */
  looksWithoutIdea(rule: IdeaRule): IdeaLook[] {
    return rule.lastLooks.filter((look) => !rule.open.some((idea) => idea.symbol === look.symbol));
  }

  isPast(at: string, now: number): boolean {
    return Date.parse(at) <= now;
  }

  isCurrent(next: AnnouncedLevels | null, now: number): boolean {
    return next !== null && !this.isPast(next.candleClosesAt, now);
  }

  ofOrigin(ideas: CheckedIdea[], origin: string): CheckedIdea[] {
    return ideas.filter((idea) => idea.origin === origin);
  }

  countsText(summary: IdeaSummary): string {
    const parts = [
      `${summary.finished} terminée(s)`,
      `${summary.firstTargets} premier objectif`,
      `${summary.stops} stop`,
      `${summary.closedAfterTime} fermée(s) à la fin de leur durée`,
      `${summary.waiting} en attente`,
    ];
    if (summary.entryNotReached > 0) parts.push(`${summary.entryNotReached} sans entrée`);
    if (summary.notMeasurable > 0) parts.push(`${summary.notMeasurable} non mesurable(s)`);
    if (summary.revised > 0) parts.push(`${summary.revised} remplacée(s), non comptées`);
    return parts.join(' · ');
  }
}
