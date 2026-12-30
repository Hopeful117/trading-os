import { AsyncPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  distinctUntilChanged,
  exhaustMap,
  filter,
  map,
  merge,
  Observable,
  of,
  scan,
  shareReplay,
  startWith,
  Subject,
  switchMap,
  tap,
  timer,
} from 'rxjs';

import { MarketResponse } from '../../core/models/market-response';
import {
  AccountMarket,
  ConfirmedProductType,
  WatchedMarket,
  WatchedMarketList,
} from '../../core/models/watched-market.model';
import { MarketService } from '../../core/services/market.service';
import { WatchedMarketService } from '../../core/services/watched-market.service';
import { readAgain, readOnce, ReadingState } from '../../core/utils/reading-state';
import { dateTimeText } from '../../core/utils/reading-text';
import { errorMessage } from '../../core/utils/service-refusal';

const MAX_RESULTS = 12;
/** The first reading of an added market takes some seconds. The others are only read every some minutes. */
const FIRST_READING_CHECK_MS = 5_000;
const CHECK_MS = 60_000;

interface Change {
  busy: boolean;
  error: string | null;
}

const PROBLEMS: Record<string, string> = {
  CATALOGUE_UNAVAILABLE: 'la liste des marchés n’a pas pu être lue.',
  UNKNOWN_MARKET: 'ce marché n’est plus connu de Trading OS.',
  AMBIGUOUS_MARKET: 'plusieurs marchés portent ce nom.',
  CANDLES_UNAVAILABLE: 'ses prix passés n’ont pas pu être lus.',
  OLD_OR_MISSING_DATA: 'ses prix sont trop anciens. Le marché est peut-être fermé.',
  PARTLY_OLD_OR_MISSING_DATA: 'certaines durées manquent ou sont trop anciennes.',
};

/** Chooses the markets that Trading OS follows (Stories 0309 and 0310). It creates no plan and no order. */
@Component({
  selector: 'app-watched-markets',
  imports: [AsyncPipe, RouterLink],
  templateUrl: './watched-markets.html',
  styleUrls: ['../../shared/market-facts/market-facts.scss', './watched-markets.scss'],
})
export class WatchedMarketsPage {
  private readonly watched = inject(WatchedMarketService);
  private readonly markets = inject(MarketService);

  private readonly search$ = new BehaviorSubject('');
  private readonly confirming$ = new BehaviorSubject<AccountMarket | null>(null);
  private readonly changes$ = new Subject<() => Observable<WatchedMarketList>>();
  private readonly changed$ = new Subject<void>();
  readonly listRequests$ = new Subject<void>();
  readonly accountRequests$ = new Subject<void>();

  private readonly change$ = this.changes$.pipe(
    exhaustMap((run) =>
      run().pipe(
        tap(() => {
          this.search$.next('');
          this.confirming$.next(null);
        }),
        map((): Change => ({ busy: false, error: null })),
        catchError((error: unknown) =>
          of<Change>({ busy: false, error: errorMessage(error, 'Le changement a échoué.') }),
        ),
        // A refused change can still have added the market to Trading OS.
        tap(() => this.changed$.next()),
        startWith<Change>({ busy: true, error: null }),
      ),
    ),
    startWith<Change>({ busy: false, error: null }),
  );

  /** A change cancels a reading in progress, which could hold the list from before. */
  private readonly list$ = merge(this.listRequests$, this.changed$).pipe(
    startWith(undefined),
    switchMap(() =>
      readOnce(() => this.watched.list(), 'Les marchés suivis n’ont pas pu être lus.'),
    ),
    scan((previous, next) => ({ ...next, value: next.value ?? previous.value })),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  private readonly checks$ = this.list$.pipe(
    filter((list) => !list.loading),
    switchMap((list) =>
      timer(list.value?.markets.some(isWaiting) ? FIRST_READING_CHECK_MS : CHECK_MS),
    ),
    tap(() => this.listRequests$.next()),
    map(() => undefined),
    startWith(undefined),
  );

  /** Asked to cTrader only once the trader searches. */
  private readonly account$ = this.search$.pipe(
    map((search) => simplified(search) !== ''),
    distinctUntilChanged(),
    scan((searched, now) => searched || now, false),
    distinctUntilChanged(),
    switchMap((searched) =>
      searched
        ? readAgain(
            () => this.watched.accountMarkets(),
            merge(this.accountRequests$, this.changed$),
            'Les marchés du compte cTrader n’ont pas pu être lus.',
          )
        : of<ReadingState<AccountMarket[]>>({ loading: false, value: null, error: null }),
    ),
  );

  readonly viewModel$ = combineLatest([
    this.list$,
    readAgain(
      () => this.markets.findAll(),
      this.changed$,
      'Les marchés de Trading OS n’ont pas pu être lus.',
    ),
    this.account$,
    this.search$,
    this.confirming$,
    this.change$,
    this.checks$,
  ]).pipe(
    map(([list, catalogue, account, search, confirming, change]) => {
      const value = list.value;
      return {
        list,
        catalogue,
        account,
        search,
        searching: simplified(search) !== '',
        confirming,
        change,
        full: value !== null && value.markets.length >= value.maximum,
        known: value === null ? [] : findKnown(catalogue.value ?? [], value, search),
        others: findOthers(account.value ?? [], search),
      };
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly dateTimeText = dateTimeText;
  readonly isWaiting = isWaiting;

  problemText(market: WatchedMarket): string | null {
    if (market.lastProblem === null) return null;
    return PROBLEMS[market.lastProblem] ?? 'il n’a pas pu être lu.';
  }

  search(text: string): void {
    this.confirming$.next(null);
    this.search$.next(text);
  }

  add(market: MarketResponse): void {
    this.changes$.next(() => this.watched.add(market.marketId));
  }

  remove(market: WatchedMarket): void {
    this.changes$.next(() => this.watched.remove(market.symbol));
  }

  confirm(market: AccountMarket | null): void {
    this.confirming$.next(market);
  }

  addFromAccount(market: AccountMarket, productType: ConfirmedProductType): void {
    this.changes$.next(() => this.watched.addFromAccount(market, productType));
  }
}

/** Added, or added again, and not read since. */
function isWaiting(market: WatchedMarket): boolean {
  return (
    market.lastReadingAt === null || Date.parse(market.lastReadingAt) < Date.parse(market.addedAt)
  );
}

/** With the same name as a CFD and as a spot market, only the CFD can be watched. */
function findKnown(
  catalogue: MarketResponse[],
  list: WatchedMarketList,
  search: string,
): MarketResponse[] {
  const text = simplified(search);
  if (text === '') return [];
  const candidates = catalogue.filter((market) => market.provider === list.provider);
  return candidates
    .filter(
      (market) =>
        market.identityResolved === true &&
        simplified(market.symbol).includes(text) &&
        !list.markets.some((watched) => watched.symbol === market.symbol) &&
        (market.productType === 'CFD' ||
          !candidates.some(
            (other) => other.symbol === market.symbol && other.productType === 'CFD',
          )),
    )
    .slice(0, MAX_RESULTS);
}

function findOthers(account: AccountMarket[], search: string): AccountMarket[] {
  const text = simplified(search);
  if (text === '') return [];
  return account
    .filter((market) =>
      [market.symbol, market.providerName, market.description ?? ''].some((name) =>
        simplified(name).includes(text),
      ),
    )
    .slice(0, MAX_RESULTS);
}

/** So that "eurusd" finds "EUR/USD". */
function simplified(text: string): string {
  return text.toLowerCase().replace(/[^a-z0-9]/g, '');
}
