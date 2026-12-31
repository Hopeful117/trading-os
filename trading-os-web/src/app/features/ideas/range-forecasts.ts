import { AsyncPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  from,
  map,
  mergeMap,
  Observable,
  of,
  scan,
  shareReplay,
  startWith,
  Subject,
  switchMap,
} from 'rxjs';

import { RangeForecast } from '../../core/models/idea.model';
import { WatchedMarket } from '../../core/models/watched-market.model';
import { IdeaService } from '../../core/services/idea.service';
import { WatchedMarketService } from '../../core/services/watched-market.service';
import { timesText } from '../../core/utils/idea-text';
import { ReadingState, readAgain, readOnce } from '../../core/utils/reading-state';
import { dateTimeText, numberText } from '../../core/utils/reading-text';

const AT_THE_SAME_TIME = 3;

const TRACK_STATUSES: Record<string, string> = {
  NOT_VERIFIED_YET: 'Pas encore vérifié sur ce marché.',
  BETTER_THAN_USUAL_RANGE: 'Vérifié : plus juste que l’amplitude habituelle.',
  NOT_BETTER_THAN_USUAL_RANGE: 'Vérifié : pas mieux que l’amplitude habituelle.',
};

const ANNOUNCEMENT_STATES: Record<string, string> = {
  ANNOUNCEMENT: 'avec une annonce',
  NONE_KNOWN: 'sans annonce connue',
  UNKNOWN: 'calendrier non lu',
};

type Forecasts = Record<string, ReadingState<RangeForecast>>;

/** How far each watched market can move in the next four hours (Story 0315). It gives no direction. */
@Component({
  selector: 'app-range-forecasts',
  imports: [AsyncPipe, RouterLink],
  templateUrl: './range-forecasts.html',
  styleUrl: '../../shared/market-facts/market-facts.scss',
})
export class RangeForecasts {
  private readonly ideas = inject(IdeaService);
  private readonly watched = inject(WatchedMarketService);

  readonly requests$ = new Subject<void>();
  readonly viewModel$ = readAgain(
    () => this.watched.list(),
    this.requests$,
    'Vos marchés suivis n’ont pas pu être lus.',
  ).pipe(
    switchMap((list) =>
      list.loading || list.value === null
        ? of({ list, forecasts: {} as Forecasts })
        : this.readAll(list.value.markets).pipe(map((forecasts) => ({ list, forecasts }))),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly dateTimeText = dateTimeText;
  readonly numberText = numberText;
  readonly timesText = timesText;

  statusText(status: string): string {
    return TRACK_STATUSES[status] ?? 'Fiabilité inconnue.';
  }

  announcementState(status: string): string {
    return ANNOUNCEMENT_STATES[status] ?? 'état inconnu';
  }

  /** The past figures, for example "26 à 32". */
  seenRange(periods: { seenOutOf100: number }[]): string {
    const values = periods.map((period) => period.seenOutOf100);
    return `${Math.min(...values)} à ${Math.max(...values)}`;
  }

  /** Each market appears as soon as it is read, and a failure never hides another one. */
  private readAll(markets: WatchedMarket[]): Observable<Forecasts> {
    return from(markets.filter((market) => market.marketId !== null)).pipe(
      mergeMap(
        (market) =>
          readOnce(
            () => this.ideas.forecast(market.marketId!),
            'La prévision n’a pas pu être lue.',
          ).pipe(map((state) => ({ symbol: market.symbol, state }))),
        AT_THE_SAME_TIME,
      ),
      scan((all, one) => ({ ...all, [one.symbol]: one.state }), {} as Forecasts),
      startWith({} as Forecasts),
    );
  }
}
