import { AsyncPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  distinctUntilChanged,
  EMPTY,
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
  withLatestFrom,
} from 'rxjs';

import {
  canReceiveOrder,
  marketOriginText,
  marketProductTypeLabel,
  MarketResponse,
} from '../../core/models/market-response';
import { MarketWatch, WatchedSituation } from '../../core/models/market-watch.model';
import {
  AccountMarket,
  ConfirmedProductType,
  WatchedMarket,
  WatchedMarketList,
} from '../../core/models/watched-market.model';
import { MarketService } from '../../core/services/market.service';
import { WatchedMarketService } from '../../core/services/watched-market.service';
import { marketPricePrecision } from '../../core/utils/market-price';
import { readAgain, readOnce, ReadingState } from '../../core/utils/reading-state';
import { dateTimeText, providerText } from '../../core/utils/reading-text';
import { errorMessage } from '../../core/utils/service-refusal';
import { situationText } from '../../core/utils/situation-text';
import { LiveQuote } from './live-quote/live-quote';

const MAX_RESULTS = 12;
/** The first reading of an added market takes some seconds. The others are only read every some minutes. */
const FIRST_READING_CHECK_MS = 5_000;
const CHECK_MS = 60_000;
const HOUR_MS = 3_600_000;
const NEW_FOR_MS = 24 * HOUR_MS;
/** The provider of the watch, until its list is read. */
const WATCHED_PROVIDER = 'CTRADER';

interface Change {
  busy: boolean;
  error: string | null;
}

interface Search {
  known: { market: MarketResponse; followed: boolean; canFollow: boolean }[];
  account: AccountMarket[];
  others: MarketResponse[];
  /** At least one list was cut. */
  cut: boolean;
}

interface Row {
  watched: WatchedMarket;
  /** Null when the details could not be read. */
  market: MarketResponse | null;
  problem: string | null;
  waiting: boolean;
  situations: { text: string; isNew: boolean; when: string }[];
  /** Said only after a full reading that the watch has answered for. */
  nothing: boolean;
}

const PROBLEMS: Record<string, string> = {
  CATALOGUE_UNAVAILABLE: 'la liste des marchés n’a pas pu être lue.',
  UNKNOWN_MARKET: 'ce marché n’est plus connu de Trading OS.',
  AMBIGUOUS_MARKET: 'plusieurs marchés portent ce nom.',
  CANDLES_UNAVAILABLE: 'ses prix passés n’ont pas pu être lus.',
  OLD_OR_MISSING_DATA: 'ses prix sont trop anciens. Le marché est peut-être fermé.',
  PARTLY_OLD_OR_MISSING_DATA: 'certaines durées manquent ou sont trop anciennes.',
};

/** The markets of the trader, and the search of another one (Story 0316). It creates no plan and no order. */
@Component({
  selector: 'app-markets',
  imports: [AsyncPipe, LiveQuote, RouterLink],
  templateUrl: './markets.html',
  styleUrls: ['../../shared/market-facts/market-facts.scss', './markets.scss'],
})
export class Markets {
  private readonly watched = inject(WatchedMarketService);
  private readonly markets = inject(MarketService);

  private readonly search$ = new BehaviorSubject('');
  private readonly confirming$ = new BehaviorSubject<AccountMarket | null>(null);
  private readonly changes$ = new Subject<() => Observable<WatchedMarketList>>();
  private readonly changed$ = new Subject<void>();
  readonly listRequests$ = new Subject<void>();
  readonly catalogueRequests$ = new Subject<void>();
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

  /** One hour is enough: what is older and still there comes in the answer too, without a limit. */
  private readonly watch$ = this.list$.pipe(
    filter((list) => !list.loading),
    switchMap(() =>
      readOnce(
        () => this.watched.watch(new Date(Date.now() - HOUR_MS)),
        'Les situations n’ont pas pu être lues.',
      ),
    ),
    scan((previous, next) => (next.loading ? { ...next, value: previous.value } : next)),
    startWith<ReadingState<MarketWatch>>({ loading: true, value: null, error: null }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  /** Only the followed markets, not the whole catalogue. */
  private readonly details$ = this.list$.pipe(
    filter((list) => !list.loading),
    switchMap((list) => {
      const ids = (list.value?.markets ?? []).flatMap((market) => market.marketId ?? []);
      return ids.length === 0
        ? of<ReadingState<MarketResponse[]>>({ loading: false, value: [], error: null })
        : readOnce(
            () => this.markets.findByIds(ids),
            'Le détail des marchés suivis n’a pas pu être lu.',
          );
    }),
    scan((previous, next) => ({ ...next, value: next.value ?? previous.value })),
    startWith<ReadingState<MarketResponse[]>>({ loading: true, value: null, error: null }),
  );

  /** The next reading waits for the end of this one. */
  private readonly checks$ = this.watch$.pipe(
    withLatestFrom(this.list$),
    switchMap(([watch, list]) =>
      watch.loading
        ? EMPTY
        : timer(isIncomplete(list.value, watch.value) ? FIRST_READING_CHECK_MS : CHECK_MS),
    ),
    tap(() => this.listRequests$.next()),
    map(() => undefined),
    startWith(undefined),
  );

  private readonly catalogue$ = this.onceSearched(
    () => this.markets.findAll(),
    this.catalogueRequests$,
    'Les marchés de Trading OS n’ont pas pu être lus.',
  );

  private readonly account$ = this.onceSearched(
    () => this.watched.accountMarkets(),
    this.accountRequests$,
    'Les marchés du compte cTrader n’ont pas pu être lus.',
  );

  readonly viewModel$ = combineLatest([
    combineLatest([this.list$, this.watch$, this.details$]),
    combineLatest([this.search$, this.catalogue$, this.account$]),
    this.confirming$,
    this.change$,
    this.checks$,
  ]).pipe(
    map(([[list, watch, details], [search, catalogue, account], confirming, change]) => ({
      list,
      watch,
      details,
      rows: rows(list.value, watch.value, details.value),
      search,
      searching: simplified(search) !== '',
      results: results(list.value, catalogue.value ?? [], account.value ?? [], search),
      catalogue,
      account,
      confirming,
      change,
      full: list.value !== null && list.value.markets.length >= list.value.maximum,
      /** Without the list, nobody knows what is already followed. */
      cannotFollow:
        change.busy || list.value === null || list.value.markets.length >= list.value.maximum,
    })),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly canReceiveOrder = canReceiveOrder;
  readonly dateTimeText = dateTimeText;
  readonly marketOriginText = marketOriginText;
  readonly marketPricePrecision = marketPricePrecision;
  readonly productTypeLabel = marketProductTypeLabel;
  readonly providerText = providerText;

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

  /** The catalogue is large and the account belongs to cTrader: both are read only once the trader searches. */
  private onceSearched<T>(
    load: () => Observable<T>,
    requests$: Observable<void>,
    fallback: string,
  ): Observable<ReadingState<T>> {
    return this.search$.pipe(
      map((search) => simplified(search) !== ''),
      scan((searched, now) => searched || now, false),
      distinctUntilChanged(),
      switchMap((searched) =>
        searched
          ? readAgain(load, merge(requests$, this.changed$), fallback)
          : of<ReadingState<T>>({ loading: false, value: null, error: null }),
      ),
    );
  }
}

/** Added, or added again, and not read since. */
function isWaiting(market: WatchedMarket): boolean {
  return (
    market.lastReadingAt === null || Date.parse(market.lastReadingAt) < Date.parse(market.addedAt)
  );
}

/** The watch leaves the readings of the last seconds to the next question. */
function covers(watch: MarketWatch, market: WatchedMarket): boolean {
  return (
    market.lastReadingAt === null || Date.parse(watch.until) >= Date.parse(market.lastReadingAt)
  );
}

function isIncomplete(list: WatchedMarketList | null, watch: MarketWatch | null): boolean {
  return (list?.markets ?? []).some(
    (market) => isWaiting(market) || (watch !== null && !covers(watch, market)),
  );
}

function rows(
  list: WatchedMarketList | null,
  watch: MarketWatch | null,
  details: MarketResponse[] | null,
): Row[] {
  return (list?.markets ?? []).map((watched) => {
    const present = watch === null ? [] : presentSituations(watch, watched.symbol);
    const problem =
      watched.lastProblem === null
        ? null
        : (PROBLEMS[watched.lastProblem] ?? 'il n’a pas pu être lu.');
    const waiting = isWaiting(watched);
    return {
      watched,
      market: details?.find((market) => market.marketId === watched.marketId) ?? null,
      problem,
      waiting,
      situations: waiting
        ? []
        : present.map((situation) => ({
            text: watchedSituationText(situation),
            isNew: isNew(situation, watch!),
            when: whenText(situation, problem !== null),
          })),
      nothing:
        !waiting &&
        problem === null &&
        present.length === 0 &&
        watch !== null &&
        watch.olderNewSituationsLeftOut === 0 &&
        covers(watch, watched),
    };
  });
}

/** The most recent first. */
function presentSituations(watch: MarketWatch, symbol: string): WatchedSituation[] {
  return [...watch.newSituations, ...watch.alreadyPresent]
    .filter((situation) => situation.symbol === symbol && situation.endedAt === null)
    .sort((first, second) => Date.parse(second.appearedAt) - Date.parse(first.appearedAt));
}

function watchedSituationText(situation: WatchedSituation): string {
  const { levelPrice, levelType, levelAt } = situation;
  return situationText({
    ...situation,
    level:
      levelPrice === null || levelType === null || levelAt === null
        ? null
        : { price: levelPrice, type: levelType, at: levelAt },
  });
}

/** What was there at the first reading did not appear: nobody knows since when it is there. */
function isNew(situation: WatchedSituation, watch: MarketWatch): boolean {
  return (
    situation.absentAt !== null &&
    Date.parse(watch.until) - Date.parse(situation.appearedAt) < NEW_FOR_MS
  );
}

function whenText(situation: WatchedSituation, incomplete: boolean): string {
  const start = `${situation.absentAt === null ? 'Déjà là' : 'Apparu'} ${dateTimeText(situation.appearedAt)}`;
  return incomplete ? `${start}, vu la dernière fois ${dateTimeText(situation.lastSeenAt)}` : start;
}

function results(
  list: WatchedMarketList | null,
  catalogue: MarketResponse[],
  account: AccountMarket[],
  search: string,
): Search {
  const text = simplified(search);
  if (text === '') return { known: [], account: [], others: [], cut: false };
  const provider = list?.provider ?? WATCHED_PROVIDER;
  const found = catalogue
    .filter(
      (market) => market.identityResolved === true && simplified(market.symbol).includes(text),
    )
    .sort(closestFirst(text));
  const candidates = catalogue.filter((market) => market.provider === provider);
  const known = found
    .filter((market) => market.provider === provider)
    .map((market) => {
      // With the same name as a CFD and as a spot market, only the CFD can be watched.
      const canWatch =
        market.productType === 'CFD' ||
        !candidates.some((other) => other.symbol === market.symbol && other.productType === 'CFD');
      const followed =
        canWatch && (list?.markets ?? []).some((watched) => watched.symbol === market.symbol);
      return { market, followed, canFollow: canWatch && !followed };
    });
  const accountFound = account
    .filter((market) =>
      [market.symbol, market.providerName, market.description ?? ''].some((name) =>
        simplified(name).includes(text),
      ),
    )
    .sort(closestFirst(text));
  const others = found.filter((market) => market.provider !== provider);
  return {
    known: known.slice(0, MAX_RESULTS),
    account: accountFound.slice(0, MAX_RESULTS),
    others: others.slice(0, MAX_RESULTS),
    cut: [known, accountFound, others].some((all) => all.length > MAX_RESULTS),
  };
}

/** The names that start with the text, then the alphabetical order. */
function closestFirst(text: string) {
  return (first: { symbol: string }, second: { symbol: string }): number =>
    Number(simplified(second.symbol).startsWith(text)) -
      Number(simplified(first.symbol).startsWith(text)) ||
    first.symbol.localeCompare(second.symbol);
}

/** So that "eurusd" finds "EUR/USD". */
function simplified(text: string): string {
  return text.toLowerCase().replace(/[^a-z0-9]/g, '');
}
