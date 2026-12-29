import { AsyncPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import {
  BehaviorSubject,
  combineLatest,
  exhaustMap,
  map,
  Observable,
  of,
  shareReplay,
  startWith,
  Subject,
  switchMap,
} from 'rxjs';

import { MarketComparison, MarketLinks } from '../../core/models/market-comparison.model';
import { MarketResponse } from '../../core/models/market-response';
import { MarketReadingService } from '../../core/services/market-reading.service';
import { MarketService } from '../../core/services/market.service';
import { readAgain, readOnce, ReadingState } from '../../core/utils/reading-state';
import { providerText } from '../../core/utils/reading-text';
import { MarketLinksPanel } from './market-links';
import { MarketSituations } from './market-situations';

export const MIN_MARKETS = 2;
export const MAX_MARKETS = 10;
const MAX_RESULTS = 12;
const STORAGE_KEY = 'market-comparison-choice';

/** The links are absent until the comparison has ended. */
interface ComparisonState {
  marketIds: string[];
  comparison: ReadingState<MarketComparison>;
  links: ReadingState<MarketLinks> | null;
}

/** Helps to choose which market to open (Story 0285). It calculates, ranks and advises nothing. */
@Component({
  selector: 'app-market-comparison',
  imports: [AsyncPipe, MarketLinksPanel, MarketSituations],
  templateUrl: './market-comparison.html',
  styleUrls: ['../../shared/market-facts/market-facts.scss', './market-comparison.scss'],
})
export class MarketComparisonPage {
  private readonly markets = inject(MarketService);
  private readonly readings = inject(MarketReadingService);

  /** Null until the trader has made a choice in this browser. */
  private readonly choice$ = new BehaviorSubject<string[] | null>(storedChoice());
  private readonly search$ = new BehaviorSubject('');
  private readonly starts$ = new Subject<string[]>();
  readonly catalogueRequests$ = new Subject<void>();

  /** The readings follow each other, to respect the request limit of cTrader. */
  private readonly state$ = this.starts$.pipe(
    exhaustMap((marketIds) => this.read(marketIds)),
    startWith(null),
  );

  readonly viewModel$ = combineLatest([
    readAgain(
      () => this.markets.findAll(),
      this.catalogueRequests$,
      'Les marchés n’ont pas pu être lus.',
    ),
    this.choice$,
    this.search$,
    this.state$,
  ]).pipe(
    map(([catalogue, choice, search, state]) => {
      const readable = (catalogue.value ?? []).filter((market) => market.identityResolved === true);
      const chosen = chosenMarkets(readable, choice);
      return {
        catalogue,
        chosen,
        search,
        found: this.find(readable, chosen, search),
        problem: choiceProblem(chosen.length),
        full: chosen.length >= MAX_MARKETS,
        state,
        loading: state !== null && (state.comparison.loading || state.links?.loading === true),
        choiceChanged: state !== null && !sameMarkets(state.marketIds, chosen),
        names: new Map(
          readable.map((market) => [
            market.marketId,
            `${market.symbol} (${providerText(market.provider)})`,
          ]),
        ),
      };
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly maximum = MAX_MARKETS;
  readonly providerText = providerText;

  search(text: string): void {
    this.search$.next(text);
  }

  add(chosen: MarketResponse[], market: MarketResponse): void {
    this.choose([...chosen, market]);
    this.search$.next('');
  }

  remove(chosen: MarketResponse[], market: MarketResponse): void {
    this.choose(chosen.filter((other) => other.marketId !== market.marketId));
  }

  start(chosen: MarketResponse[]): void {
    this.starts$.next(chosen.map((market) => market.marketId));
  }

  private choose(markets: MarketResponse[]): void {
    const marketIds = markets.map((market) => market.marketId);
    localStorage.setItem(STORAGE_KEY, JSON.stringify(marketIds));
    this.choice$.next(marketIds);
  }

  private read(marketIds: string[]): Observable<ComparisonState> {
    return readOnce(() => this.readings.compare(marketIds), 'La comparaison a échoué.').pipe(
      switchMap((comparison) =>
        comparison.loading
          ? of({ marketIds, comparison, links: null })
          : readOnce(
              () => this.readings.links(marketIds),
              'La lecture des devises et des liens a échoué.',
            ).pipe(map((links) => ({ marketIds, comparison, links }))),
      ),
    );
  }

  private find(
    readable: MarketResponse[],
    chosen: MarketResponse[],
    search: string,
  ): MarketResponse[] {
    const text = simplified(search);
    if (text === '') return [];
    return readable
      .filter((market) => !chosen.includes(market) && simplified(market.symbol).includes(text))
      .slice(0, MAX_RESULTS);
  }
}

/** The first time, the cTrader markets. A market that no longer exists leaves the choice. */
function chosenMarkets(readable: MarketResponse[], choice: string[] | null): MarketResponse[] {
  if (choice === null) {
    return readable.filter((market) => market.provider === 'CTRADER').slice(0, MAX_MARKETS);
  }
  return choice
    .map((marketId) => readable.find((market) => market.marketId === marketId))
    .filter((market) => market !== undefined);
}

function choiceProblem(count: number): string | null {
  if (count < MIN_MARKETS) return `Choisissez au moins ${MIN_MARKETS} marchés.`;
  if (count > MAX_MARKETS) return `Choisissez ${MAX_MARKETS} marchés au plus.`;
  return null;
}

function sameMarkets(marketIds: string[], chosen: MarketResponse[]): boolean {
  return (
    marketIds.length === chosen.length &&
    chosen.every((market) => marketIds.includes(market.marketId))
  );
}

/** So that "eurusd" finds "EUR/USD". */
function simplified(text: string): string {
  return text.toLowerCase().replace(/[^a-z0-9]/g, '');
}

function storedChoice(): string[] | null {
  try {
    const value: unknown = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null');
    return Array.isArray(value) && value.every((one) => typeof one === 'string') ? value : null;
  } catch {
    return null;
  }
}
