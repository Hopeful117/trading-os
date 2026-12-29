import { AsyncPipe } from '@angular/common';
import { Component, computed, inject, input } from '@angular/core';
import { toObservable } from '@angular/core/rxjs-interop';
import { shareReplay, Subject, switchMap } from 'rxjs';

import {
  FollowedPosition,
  FollowedProtection,
  FollowedReference,
  FollowedTimeframe,
} from '../../../core/models/position-follow-up.model';
import { ReadingLevel } from '../../../core/models/market-reading.model';
import { PositionService } from '../../../core/services/position.service';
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

const REASONS: Record<string, string> = {
  POSITION_DIRECTION_UNKNOWN: 'Le sens de la position n’est pas connu.',
  MARKET_NOT_FOUND: 'Le marché de cette position n’est pas reconnu.',
  UNKNOWN_MARKET: 'Le marché de cette position n’est pas reconnu.',
  TIME_LIMIT: 'La lecture du marché a pris trop de temps. Réessayez dans un instant.',
};

const TRENDS: Record<string, string> = {
  WITH_POSITION: 'Tendance dans le sens de la position',
  AGAINST_POSITION: 'Tendance contre la position',
  NO_CLEAR_TREND: 'Sans tendance nette',
};

const REFERENCES: Record<string, string> = {
  PREVIOUS_DAY_HIGH: 'plus haut du jour précédent',
  PREVIOUS_DAY_LOW: 'plus bas du jour précédent',
  PREVIOUS_WEEK_HIGH: 'plus haut de la semaine précédente',
  PREVIOUS_WEEK_LOW: 'plus bas de la semaine précédente',
};

interface Way {
  name: string;
  steps: { price: number; distance: number; inAtr: string | null; name: string }[];
  withoutLevel: string[];
  notRead: string[];
}

/** Shows one position compared with its market (Story 0284). It changes no position. */
@Component({
  selector: 'app-position-follow-up',
  imports: [AsyncPipe, ComingAnnouncementsList],
  templateUrl: './position-follow-up.html',
  styleUrl: '../../../shared/market-facts/market-facts.scss',
})
export class PositionFollowUpPanel {
  readonly accountId = input.required<string>();
  readonly positionId = input.required<string>();

  private readonly positions = inject(PositionService);
  private readonly selected = computed(() => ({
    accountId: this.accountId(),
    positionId: this.positionId(),
  }));
  readonly requests$ = new Subject<void>();

  readonly state$ = toObservable(this.selected).pipe(
    switchMap(({ accountId, positionId }) =>
      readAgain(
        () => this.positions.getPositionFollowUp(accountId, positionId),
        this.requests$,
        'Le suivi de la position a échoué.',
      ),
    ),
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

  reasonText(reason: string): string {
    return REASONS[reason] ?? 'Le marché de cette position n’a pas pu être lu.';
  }

  trendText(trend: string): string {
    return TRENDS[trend] ?? 'Tendance inconnue';
  }

  stopText(stop: FollowedProtection): string {
    if (stop.status === 'MISSING') return 'Cette position n’a pas de stop loss.';
    if (stop.status === 'UNKNOWN') return 'Le courtier ne dit pas s’il y a un stop loss.';
    if (stop.status === 'PASSED') {
      return 'Le prix a atteint ou dépassé le stop. La position est peut-être déjà fermée : vérifiez chez le courtier.';
    }
    return '';
  }

  targetText(target: FollowedProtection): string {
    if (target.status === 'MISSING') return 'Cette position n’a pas d’objectif.';
    if (target.status === 'UNKNOWN') return 'Le courtier ne dit pas s’il y a un objectif.';
    if (target.status === 'PASSED') {
      return 'Le prix a atteint ou dépassé l’objectif. La position est peut-être déjà fermée : vérifiez chez le courtier.';
    }
    return '';
  }

  /** What the price meets before the stop and before the target, the nearest first. */
  ways(position: FollowedPosition): Way[] {
    const { stopLoss, target, dayAndWeek, timeframes } = position;
    return [
      ...(stopLoss.distance === null
        ? []
        : [this.way('le stop', dayAndWeek?.beforeStop, timeframes, (one) => one.levelsBeforeStop)]),
      ...(target.distance === null
        ? []
        : [
            this.way(
              'l’objectif',
              dayAndWeek?.beforeTarget,
              timeframes,
              (one) => one.levelsBeforeTarget,
            ),
          ]),
    ];
  }

  private way(
    name: string,
    references: FollowedReference[] = [],
    timeframes: FollowedTimeframe[],
    levelsOf: (timeframe: FollowedTimeframe) => ReadingLevel[],
  ): Way {
    const read = timeframes.filter((timeframe) => this.hasCandles(timeframe));
    const levels = read.flatMap((timeframe) =>
      levelsOf(timeframe).map((level) => ({
        price: level.price,
        distance: level.distance,
        inAtr: atrText(level.distanceInAtr),
        name:
          `${level.type === 'HIGH' ? 'sommet' : 'creux'} en ${intervalText(timeframe.interval)}` +
          (level.protectedLevel ? ' · niveau clé de la tendance' : ''),
      })),
    );
    const highsAndLows = references.map((reference) => ({
      price: reference.price,
      distance: reference.distance,
      inAtr: null,
      name: REFERENCES[reference.type] ?? 'repère inconnu',
    }));
    return {
      name,
      steps: [...levels, ...highsAndLows].sort((one, other) => one.distance - other.distance),
      withoutLevel: read
        .filter((timeframe) => levelsOf(timeframe).length === 0)
        .map((timeframe) => intervalText(timeframe.interval)),
      notRead: timeframes
        .filter((timeframe) => !this.hasCandles(timeframe))
        .map((timeframe) => intervalText(timeframe.interval)),
    };
  }

  hasCandles(timeframe: FollowedTimeframe): boolean {
    return timeframe.status !== 'MISSING' && timeframe.status !== 'UNAVAILABLE';
  }

  moveText(position: FollowedPosition): string {
    const move = position.moveSinceEntry;
    if (move === null) return 'inconnu';
    if (move === 0) return 'au prix d’entrée';
    return `${distanceText(move)} ${move > 0 ? 'en gain' : 'en perte'}`;
  }
}
