import { AsyncPipe } from '@angular/common';
import { Component, inject, input } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { combineLatest, map, shareReplay, Subject, switchMap } from 'rxjs';

import { ReadingLevel, ReadingPeriod } from '../../../core/models/market-reading.model';
import { MarketReadingService } from '../../../core/services/market-reading.service';
import { readAgain } from '../../../core/utils/reading-state';
import {
  ageText,
  atrText,
  dateTimeText,
  distanceText,
  intervalText,
  numberText,
  priceSourceText,
  statusText,
} from '../../../core/utils/reading-text';
import { ComingAnnouncementsList } from '../../../shared/market-facts/coming-announcements';

const DIRECTIONS: Record<string, string> = {
  UP: 'Tendance à la hausse',
  DOWN: 'Tendance à la baisse',
  NEUTRAL: 'Sans tendance nette',
};

const PHASES: Record<string, string> = {
  DIRECTIONAL: 'le mouvement suit la tendance',
  PULLBACK: 'repli dans la tendance',
  EXTENDED: 'prix loin de sa moyenne',
  TRANSITION: 'la tendance est en train de changer',
};

interface HighOrLow {
  name: string;
  price: number | null;
  distance: number | null;
}

/** Shows the facts that Claude reads for one market (Story 0284). It calculates and advises nothing. */
@Component({
  selector: 'app-market-reading',
  imports: [AsyncPipe, ComingAnnouncementsList],
  templateUrl: './market-reading.html',
  styleUrl: '../../../shared/market-facts/market-facts.scss',
})
export class MarketReadingPanel {
  readonly marketId = input.required<string>();

  private readonly readings = inject(MarketReadingService);
  readonly requests$ = new Subject<void>();

  readonly viewModel$ = toObservable(this.marketId).pipe(
    switchMap((marketId) =>
      combineLatest([
        readAgain(
          () => this.readings.read(marketId),
          this.requests$,
          'La lecture du marché a échoué.',
        ),
        readAgain(
          () => this.readings.announcements(marketId),
          this.requests$,
          'Le calendrier économique ne peut pas être lu. Vérifiez les annonces ailleurs.',
        ),
      ]),
    ),
    map(([reading, announcements]) => ({
      reading,
      announcements,
      loading: reading.loading || announcements.loading,
    })),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly ageText = ageText;
  readonly atrText = atrText;
  readonly dateTimeText = dateTimeText;
  readonly distanceText = distanceText;
  readonly intervalText = intervalText;
  readonly numberText = numberText;
  readonly priceSourceText = priceSourceText;
  readonly statusText = statusText;

  directionText(direction: string | null): string {
    return DIRECTIONS[direction ?? ''] ?? 'Tendance inconnue';
  }

  phaseText(phase: string | null): string {
    return PHASES[phase ?? ''] ?? 'phase inconnue';
  }

  /** The highest first, like on a chart. */
  fromTheTop(levels: ReadingLevel[]): ReadingLevel[] {
    return [...levels].sort((first, second) => second.price - first.price);
  }

  sideText(distance: number): string {
    if (distance === 0) return 'au niveau du prix';
    return `${distanceText(distance)} ${distance > 0 ? 'au-dessus' : 'en dessous'}`;
  }

  highsAndLows(day: ReadingPeriod | null, week: ReadingPeriod | null): HighOrLow[] {
    return [
      { name: 'Jour précédent', period: day },
      { name: 'Semaine précédente', period: week },
    ].flatMap<HighOrLow>(({ name, period }) =>
      period === null
        ? [{ name, price: null, distance: null }]
        : [
            { name: `${name}, plus haut`, price: period.high, distance: period.highDistance },
            { name: `${name}, plus bas`, price: period.low, distance: period.lowDistance },
          ],
    );
  }
}
