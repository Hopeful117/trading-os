import { AsyncPipe, DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, effect, inject, input, output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import {
  catchError,
  exhaustMap,
  map,
  merge,
  Observable,
  of,
  shareReplay,
  startWith,
  Subject,
  switchMap,
  takeUntil,
  takeWhile,
  tap,
  timer,
  throwError,
} from 'rxjs';

import { Account } from '../../../core/models/account.model';
import {
  ActiveScanMarketResult,
  ActiveScanResponse,
  CreateActiveScanRequest,
  ActiveScanScopeResolutionResponse,
  isActiveScanTerminal,
} from '../../../core/models/active-scan.model';
import { MarketResponse } from '../../../core/models/market-response';
import { marketProductTypeLabel } from '../../../core/models/market-response';
import { OpportunityResponse } from '../../../core/models/opportunity.model';
import { ChallengeReadiness } from '../../../core/models/decision-context.model';
import { serviceRefusal } from '../../../core/utils/service-refusal';
import { TradePreparationFailure } from '../../../core/utils/trade-flow-error';
import { AccountService } from '../../../core/services/account.service';
import { ActiveScanService } from '../../../core/services/active-scan.service';
import { MarketService } from '../../../core/services/market.service';
import { MarketDiscoveryService } from '../../../core/services/market-discovery.service';
import { v4 as uuidv4 } from 'uuid';
import { SCAN_POLL_INTERVAL_MS } from './scan-poll-interval';

export type ScanSessionError = 'CONFLICT' | 'UNAUTHORIZED' | 'UNAVAILABLE' | 'INELIGIBLE';

export interface ScanAccountsState {
  loaded: boolean;
  accounts: Account[];
}

export type ScanMarketCatalogueState =
  | { status: 'loading'; markets: MarketResponse[] }
  | { status: 'loaded'; markets: MarketResponse[] }
  | { status: 'error'; markets: MarketResponse[] };

export type ScanScopeMode = 'SPECIFIC' | 'ALL_ELIGIBLE';

export type ScanResultFilter =
  'ALL' | 'OPPORTUNITY' | 'NO_OPPORTUNITY' | 'EXCLUDED' | 'FAILED' | 'PROCESSING';

export type ScanPanelView =
  | { status: 'idle' }
  | { status: 'submitting' }
  | { status: 'running'; scan: ActiveScanResponse }
  | { status: 'terminal'; scan: ActiveScanResponse }
  | { status: 'error'; error: ScanSessionError; reasons?: string[]; detail?: string };

@Component({
  selector: 'app-scan-panel',
  imports: [AsyncPipe, DatePipe, FormsModule],
  templateUrl: './scan-panel.html',
  styleUrl: './scan-panel.scss',
})
export class ScanPanel {
  private readonly activeScanService = inject(ActiveScanService);
  private readonly accountService = inject(AccountService);
  private readonly marketService = inject(MarketService);
  private readonly marketDiscovery = inject(MarketDiscoveryService);

  /** Emitted once when a tracked scan reaches any terminal backend status. */
  readonly scanCompleted = output<ActiveScanResponse>();
  readonly accountSelected = output<string>();
  readonly marketSelected = output<string>();
  readonly opportunitySelected = output<OpportunityResponse>();
  readonly embeddedAccountId = input<string | null | undefined>(undefined);
  readonly selectableMarketIds = input<readonly string[] | null>(null);
  readonly showAccountSelector = input(true);
  readonly openingOpportunityId = input<string | null>(null);
  readonly preparationErrors = input<Record<string, TradePreparationFailure>>({});
  readonly readiness = input<ChallengeReadiness | null | undefined>(undefined);

  accountId = '';
  objective = '';
  marketSearch = '';
  scopeMode: ScanScopeMode | '' = '';
  selectedMarketIds: string[] = [];
  resultFilter: ScanResultFilter = 'ALL';
  catalogueAvailable = false;

  private readonly runSubject = new Subject<CreateActiveScanRequest>();
  private readonly resetSubject = new Subject<void>();
  private readonly accountsRefreshSubject = new Subject<void>();
  private readonly marketsRefreshSubject = new Subject<void>();
  private marketById = new Map<string, MarketResponse>();
  private embeddedAccountInitialized = false;

  readonly view$: Observable<ScanPanelView>;
  readonly busy$: Observable<boolean>;
  readonly accounts$: Observable<ScanAccountsState>;
  readonly markets$: Observable<ScanMarketCatalogueState>;

  constructor() {
    const pollIntervalMs = inject(SCAN_POLL_INTERVAL_MS);

    this.accounts$ = this.accountsRefreshSubject.pipe(
      startWith(undefined),
      switchMap(() =>
        this.accountService.getAccounts().pipe(
          map((accounts) => ({ loaded: true, accounts })),
          catchError(() => of({ loaded: false, accounts: [] as Account[] })),
        ),
      ),
      shareReplay({
        bufferSize: 1,
        refCount: true,
      }),
    );

    this.markets$ = this.marketsRefreshSubject.pipe(
      startWith(undefined),
      switchMap(() =>
        this.marketService.findAll().pipe(
          map((markets) => {
            this.catalogueAvailable = true;
            const sortedMarkets = this.marketDiscovery.sortMarkets(markets);
            this.marketById = new Map(sortedMarkets.map((market) => [market.marketId, market]));
            const selectableIds = new Set(
              sortedMarkets
                .filter(
                  (market) =>
                    this.isSelectableCatalogueMarket(market) &&
                    this.canSelectMarket(market.marketId),
                )
                .map((market) => market.marketId),
            );
            this.selectedMarketIds = this.selectedMarketIds.filter((marketId) =>
              selectableIds.has(marketId),
            );
            return { status: 'loaded' as const, markets: sortedMarkets };
          }),
          catchError(() => {
            this.catalogueAvailable = false;
            this.marketById.clear();
            return of({ status: 'error' as const, markets: [] as MarketResponse[] });
          }),
          startWith({ status: 'loading' as const, markets: [] as MarketResponse[] }),
        ),
      ),
      shareReplay({
        bufferSize: 1,
        refCount: true,
      }),
    );

    const resetView$: Observable<ScanPanelView> = this.resetSubject.pipe(
      map((): ScanPanelView => ({ status: 'idle' })),
    );
    const scanView$: Observable<ScanPanelView> = this.runSubject.pipe(
      exhaustMap((command) =>
        this.runSession(command, pollIntervalMs).pipe(takeUntil(this.resetSubject)),
      ),
    );
    this.view$ = merge(resetView$, scanView$).pipe(
      startWith<ScanPanelView>({ status: 'idle' }),
      shareReplay({
        bufferSize: 1,
        refCount: true,
      }),
    );

    this.busy$ = this.view$.pipe(
      map((view) => view.status === 'submitting' || view.status === 'running'),
    );

    effect(() => {
      const accountId = this.embeddedAccountId();
      if (accountId === undefined) {
        return;
      }

      if (!this.embeddedAccountInitialized) {
        this.embeddedAccountInitialized = true;
        this.accountId = accountId ?? '';
        return;
      }

      if (this.accountId !== (accountId ?? '')) {
        this.accountId = accountId ?? '';
        this.resetForAccount();
      }
    });
  }

  reloadAccounts(): void {
    this.accountsRefreshSubject.next();
  }

  reloadMarkets(): void {
    this.marketsRefreshSubject.next();
  }

  selectAccount(accountId: string): void {
    this.accountId = accountId;
    this.accountSelected.emit(accountId);
  }

  canRun(): boolean {
    if (!this.accountId || !this.scopeMode) {
      return false;
    }
    const readiness = this.readiness();
    if (readiness !== undefined && readiness !== null && readiness.status !== 'READY') {
      return false;
    }
    return (
      this.scopeMode === 'ALL_ELIGIBLE' ||
      (this.catalogueAvailable && this.selectedMarketIds.length > 0)
    );
  }

  runScan(): void {
    if (!this.canRun()) {
      return;
    }

    this.runSubject.next({
      accountId: this.accountId,
      objective: this.objective.trim() || undefined,
      ...(this.scopeMode === 'SPECIFIC' ? { requestedMarketIds: [...this.selectedMarketIds] } : {}),
      scopeMode: this.scopeMode === 'SPECIFIC' ? 'SELECTED' : 'ALL_ELIGIBLE',
      tradeabilityEvidenceProfile: 'FOREX_QUOTE_BASIC',
    });
  }

  scanFromView(view: ScanPanelView): ActiveScanResponse | null {
    return view.status === 'running' || view.status === 'terminal' ? view.scan : null;
  }

  filteredMarkets(scan: ActiveScanResponse): ActiveScanMarketResult[] {
    return scan.markets.filter((market) => {
      switch (this.resultFilter) {
        case 'OPPORTUNITY':
          return market.opportunities.length > 0;
        case 'NO_OPPORTUNITY':
          return market.outcome === 'COMPLETED_NO_OPPORTUNITY';
        case 'EXCLUDED':
          return market.outcome === 'EXCLUDED';
        case 'FAILED':
          return ['FAILED', 'CANCELLED', 'EXPIRED'].includes(market.outcome ?? '');
        case 'PROCESSING':
          return market.outcome === 'RUNNING' || market.outcome === null;
        default:
          return true;
      }
    });
  }

  marketLabel(marketId: string): string {
    return this.marketById.get(marketId)?.symbol ?? marketId;
  }

  marketProvider(marketId: string): string | null {
    return this.marketById.get(marketId)?.provider ?? null;
  }

  marketProductType(marketId: string): string {
    return marketProductTypeLabel(this.marketById.get(marketId)?.productType);
  }

  selectableMarkets(markets: MarketResponse[]): MarketResponse[] {
    return markets.filter(
      (market) => this.isSelectableCatalogueMarket(market) && this.canSelectMarket(market.marketId),
    );
  }

  filteredSelectableMarkets(markets: MarketResponse[]): MarketResponse[] {
    const query = this.marketSearch.trim().toLowerCase();
    return this.selectableMarkets(markets).filter(
      (market) =>
        !query ||
        market.marketId.toLowerCase().includes(query) ||
        this.marketDiscovery.matchesSearch(market, query),
    );
  }

  setMarketSearch(value: string): void {
    this.marketSearch = value;
  }

  readable(value: string): string {
    return value.replaceAll('_', ' ').toLowerCase();
  }

  selectOpportunity(opportunity: OpportunityResponse): void {
    if (opportunity.marketId !== null && opportunity.marketId !== undefined) {
      if (!this.canSelectMarket(opportunity.marketId)) {
        return;
      }
    }
    this.opportunitySelected.emit(opportunity);
  }

  selectMarket(marketId: string): void {
    if (!this.canSelectMarket(marketId)) {
      return;
    }
    this.marketSelected.emit(marketId);
  }

  canSelectMarket(marketId: string): boolean {
    const selectableMarketIds = this.selectableMarketIds();
    return selectableMarketIds === null || selectableMarketIds.includes(marketId);
  }

  private resetForAccount(): void {
    this.objective = '';
    this.marketSearch = '';
    this.scopeMode = '';
    this.selectedMarketIds = [];
    this.resultFilter = 'ALL';
    this.resetSubject.next();
  }

  private isSelectableCatalogueMarket(market: MarketResponse): boolean {
    // cTrader markets are quote-bootstrapped by the backend after selection.
    return market.marketState.tradable || market.provider.toUpperCase() === 'CTRADER';
  }

  private idempotencyKey(): string {
    return globalThis.crypto?.randomUUID?.() ?? uuidv4();
  }

  private runSession(
    command: CreateActiveScanRequest,
    pollIntervalMs: number,
  ): Observable<ScanPanelView> {
    return this.preflight(command).pipe(
      switchMap(() => this.activeScanService.createScan(command, this.idempotencyKey())),
      switchMap((created) => {
        const scans$ = isActiveScanTerminal(created.status)
          ? of(created)
          : this.pollUntilTerminal(created.scanId, pollIntervalMs).pipe(startWith(created));
        return scans$.pipe(
          tap((scan) => {
            if (isActiveScanTerminal(scan.status)) {
              this.scanCompleted.emit(scan);
            }
          }),
          map((scan) => this.toView(scan)),
        );
      }),
      catchError((error: unknown) => of(this.toErrorView(error))),
      startWith<ScanPanelView>({ status: 'submitting' }),
    );
  }

  private preflight(command: CreateActiveScanRequest): Observable<void> {
    if (command.scopeMode !== 'SELECTED' || !command.requestedMarketIds?.length) {
      return of(undefined);
    }

    return this.activeScanService
      .resolveScope({
        accountId: command.accountId,
        requestedMarketIds: command.requestedMarketIds,
        scopeMode: 'SELECTED',
      })
      .pipe(
        switchMap((resolution: ActiveScanScopeResolutionResponse) => {
          const excluded = resolution.decisions.filter((decision) => !decision.eligible);
          if (excluded.length > 0) {
            return throwError(
              () => new IneligibleMarketsError(excluded.flatMap((decision) => decision.reasons)),
            );
          }
          return of(undefined);
        }),
      );
  }

  private pollUntilTerminal(
    scanId: string,
    pollIntervalMs: number,
  ): Observable<ActiveScanResponse> {
    return timer(pollIntervalMs, pollIntervalMs).pipe(
      switchMap(() => this.activeScanService.findScan(scanId)),
      takeWhile((scan) => !isActiveScanTerminal(scan.status), true),
    );
  }

  private toView(scan: ActiveScanResponse): ScanPanelView {
    return isActiveScanTerminal(scan.status)
      ? { status: 'terminal', scan }
      : { status: 'running', scan };
  }

  private toErrorView(error: unknown): ScanPanelView {
    if (error instanceof IneligibleMarketsError) {
      return { status: 'error', error: 'INELIGIBLE', reasons: error.reasons };
    }

    const detail = serviceRefusal(error)?.detail;
    if (error instanceof HttpErrorResponse) {
      if (error.status === 409) {
        return { status: 'error', error: 'CONFLICT', detail };
      }

      if (error.status === 401 || error.status === 403) {
        return { status: 'error', error: 'UNAUTHORIZED', detail };
      }

      if (error.status === 422) {
        return detail
          ? { status: 'error', error: 'INELIGIBLE', detail }
          : { status: 'error', error: 'INELIGIBLE', reasons: ['INELIGIBLE_MARKET_SCOPE'] };
      }
    }

    return { status: 'error', error: 'UNAVAILABLE', detail };
  }
}

class IneligibleMarketsError extends Error {
  constructor(readonly reasons: string[]) {
    super('Selected markets are not eligible for scanning');
  }
}
