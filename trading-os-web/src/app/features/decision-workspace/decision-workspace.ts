import { AsyncPipe, CurrencyPipe, DatePipe, DecimalPipe, KeyValuePipe } from '@angular/common';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Component, DestroyRef, inject } from '@angular/core';
import { ActivatedRoute, Router } from '@angular/router';
import { RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  distinctUntilChanged,
  forkJoin,
  interval,
  map,
  Observable,
  of,
  shareReplay,
  scan,
  startWith,
  Subject,
  switchMap,
  takeUntil,
  tap,
  timer,
} from 'rxjs';

import { Account } from '../../core/models/account.model';
import { DashboardSummary } from '../../core/models/dashboard-summary.model';
import { DecisionContextResponse } from '../../core/models/decision-context.model';
import { OpportunityResponse } from '../../core/models/opportunity.model';
import { MarketResponse } from '../../core/models/market-response';
import { MarketStreamRequest } from '../../core/models/market-stream-request';
import { MarketStreamType } from '../../core/models/market-stream-type';
import { OhlcEvent } from '../../core/models/ohlc-event.model';
import { OhlcInterval } from '../../core/models/ohlc-interval';
import { OrderBookSnapshot } from '../../core/models/order-book-snapshot.model';
import { RecentTradesSnapshot } from '../../core/models/recent-trades-snapshot.model';
import { TickerEvent } from '../../core/models/ticker-event.model';
import {
  TrendContextAssessment,
  TrendContextReadModel,
  TrendContextRole,
  TrendContextTimeframeAssessment,
} from '../../core/models/trend-context.model';
import { AccountService } from '../../core/services/account.service';
import { DashboardPollEvent, DashboardService } from '../../core/services/dashboard.service';
import { DecisionContextService } from '../../core/services/decision-context.service';
import { MarketDataStreamService } from '../../core/services/market-data-stream.service';
import { MarketService } from '../../core/services/market.service';
import { OpportunityService } from '../../core/services/opportunity.service';
import { TradePlanService } from '../../core/services/trade-plan.service';
import { TrendContextService } from '../../core/services/trend-context.service';
import { keepLive } from '../../core/utils/keep-live';
import { MarketChartComponent } from '../markets/market-chart-component/market-chart-component';
import { OrderBookComponent } from '../markets/order-book-component/order-book-component';
import { RecentTradesComponent } from '../markets/recent-trades-component/recent-trades-component';
import { ManualTradeTicket } from '../trade-planning/manual-trade-ticket/manual-trade-ticket';
import { MarketQuotePanel } from './market-quote-panel/market-quote-panel';
import {
  WorkspaceContextStrip,
  WorkspaceContextView,
} from './workspace-context/workspace-context-strip';
import { DisclosureSection } from '../../shared/workstation/disclosure-section/disclosure-section';
import { StrategyNotice } from '../../shared/strategy-notice/strategy-notice';
import { ScanPanel } from '../opportunities/scan-panel/scan-panel';
import { errorMessage } from '../../core/utils/service-refusal';
import { ThesisReadiness } from './thesis-readiness/thesis-readiness';

export type DecisionWorkspaceContextView =
  | { status: 'select-account' }
  | { status: 'loading' }
  | { status: 'ready'; context: DecisionContextResponse }
  | { status: 'error' };

export type DecisionWorkspaceAccountsView =
  | { status: 'loading'; accounts: Account[] }
  | { status: 'loaded'; accounts: Account[] }
  | { status: 'error'; accounts: Account[] };

export type DecisionWorkspaceDashboardView =
  | { status: 'select-account'; summary: null }
  | { status: 'loading'; summary: null }
  | { status: 'ready'; summary: DashboardSummary; deferred: boolean; stale: boolean }
  | { status: 'deferred'; summary: null }
  | { status: 'error'; summary: null };

export type DecisionWorkspaceMarketView =
  | { status: 'none' }
  | { status: 'loading' }
  | { status: 'ineligible' }
  | { status: 'unavailable' }
  | { status: 'loaded'; market: MarketResponse }
  | { status: 'error' };

export type DecisionWorkspaceTrendContextView =
  | { status: 'none' }
  | { status: 'loading' }
  | { status: 'loaded'; readModel: TrendContextReadModel }
  | { status: 'unavailable'; message: string };

export type StreamView<T> =
  { status: 'waiting' } | { status: 'live'; data: T } | { status: 'error' };
export type MarketFreshness = 'LIVE' | 'RECENT' | 'STALE' | 'UNAVAILABLE';
export type OpportunityValidity =
  'VALID' | 'NOT_YET_VALID' | 'EXPIRED' | 'NON_ACTIONABLE' | 'UNKNOWN';
export type OpportunityDecision = 'NO_TRADE' | null;

export type HistoryView<T> =
  { status: 'loading'; data: T } | { status: 'loaded'; data: T } | { status: 'error'; data: T };

@Component({
  selector: 'app-decision-workspace',
  imports: [
    StrategyNotice,
    AsyncPipe,
    CurrencyPipe,
    DatePipe,
    DecimalPipe,
    KeyValuePipe,
    RouterLink,
    MarketChartComponent,
    OrderBookComponent,
    RecentTradesComponent,
    ManualTradeTicket,
    MarketQuotePanel,
    DisclosureSection,
    WorkspaceContextStrip,
    ScanPanel,
    ThesisReadiness,
  ],
  templateUrl: './decision-workspace.html',
  styleUrl: './decision-workspace.scss',
})
export class DecisionWorkspace {
  private readonly accountService = inject(AccountService);
  private readonly dashboardService = inject(DashboardService);
  private readonly contextService = inject(DecisionContextService);
  private readonly trendContextService = inject(TrendContextService);
  private readonly marketService = inject(MarketService);
  private readonly marketDataStreamService = inject(MarketDataStreamService);
  private readonly opportunityService = inject(OpportunityService);
  private readonly tradePlanService = inject(TradePlanService);
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);

  private readonly accountsRefreshSubject = new Subject<void>();
  private readonly selectedAccountSubject = new BehaviorSubject<string | null>(null);
  private readonly dashboardAccountSubject = new BehaviorSubject<string | null>(null);
  private readonly selectedMarketSubject = new BehaviorSubject<string | null>(null);
  private readonly selectedTimeframeSubject = new BehaviorSubject<OhlcTimeframe>(
    OHLC_TIMEFRAMES[1],
  );
  private readonly selectedOrderBookDepthSubject = new BehaviorSubject<OrderBookDepth>(
    ORDER_BOOK_DEPTHS[0],
  );
  private readonly opportunitySubject = new BehaviorSubject<OpportunityResponse | null>(null);
  private readonly opportunityRequestCancelSubject = new Subject<void>();
  private readonly opportunityPreparationCancelSubject = new Subject<void>();
  private pendingOpportunityId: string | null = null;
  private pendingOpportunityMarketId: string | null = null;
  private opportunityPreparationKey: string | null = null;

  private activeOhlcSubscription: ActiveSubscription | null = null;
  private activeOrderBookSubscription: ActiveSubscription | null = null;
  private activeTickerSubscription: ActiveSubscription | null = null;
  private activeRecentTradesSubscription: ActiveSubscription | null = null;

  selectedAccountId: string | null = null;
  selectedMarketId: string | null = null;
  manualTradeOpen = false;
  showTrendContextDetails = false;
  opportunity: OpportunityResponse | null = null;
  opportunityDecision: OpportunityDecision = null;
  opportunityPreparing = false;
  opportunityPreparationError = false;
  opportunityNoTradeError = false;
  /** The reason of the last refused action on the opportunity. */
  opportunityActionMessage = '';
  opportunityError = false;
  private opportunityRequestKey: string | null = null;
  opportunityRequestInFlight = false;

  readonly accounts$ = this.accountsRefreshSubject.pipe(
    startWith(undefined),
    switchMap(() =>
      this.accountService.getAccounts().pipe(
        map((accounts) => ({ status: 'loaded' as const, accounts })),
        catchError(() => of({ status: 'error' as const, accounts: [] as Account[] })),
        startWith({ status: 'loading' as const, accounts: [] as Account[] }),
      ),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly context$ = this.selectedAccountSubject.pipe(
    switchMap((accountId) => {
      if (accountId === null) {
        return of<DecisionWorkspaceContextView>({ status: 'select-account' });
      }

      return this.contextService.resolve(accountId).pipe(
        map((context) => ({ status: 'ready' as const, context })),
        catchError(() => of<DecisionWorkspaceContextView>({ status: 'error' })),
        startWith<DecisionWorkspaceContextView>({ status: 'loading' }),
      );
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly dashboard$ = this.dashboardAccountSubject.pipe(
    switchMap((accountId) => {
      if (accountId === null) {
        return of<DecisionWorkspaceDashboardView>({ status: 'select-account', summary: null });
      }

      return this.dashboardService.pollDashboard(accountId).pipe(
        scan(
          (previous, event: DashboardPollEvent): DecisionWorkspaceDashboardView => {
            if (event.dashboard) {
              return {
                status: 'ready',
                summary: event.dashboard,
                deferred: event.deferred,
                stale: false,
              };
            }
            if (event.deferred) {
              return previous.status === 'ready'
                ? { ...previous, deferred: true, stale: false }
                : { status: 'deferred', summary: null };
            }
            return previous.status === 'ready'
              ? { ...previous, deferred: false, stale: true }
              : { status: 'error', summary: null };
          },
          { status: 'loading', summary: null } as DecisionWorkspaceDashboardView,
        ),
        startWith<DecisionWorkspaceDashboardView>({ status: 'loading', summary: null }),
      );
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly selectedTimeframe$ = this.selectedTimeframeSubject.pipe(
    distinctUntilChanged((previous, current) => previous.minutes === current.minutes),
    shareReplay({ bufferSize: 1, refCount: true }),
  );
  readonly selectedOrderBookDepth$ = this.selectedOrderBookDepthSubject.pipe(
    distinctUntilChanged(),
    shareReplay({ bufferSize: 1, refCount: true }),
  );
  readonly ohlcIntervals = OHLC_TIMEFRAMES;
  readonly orderBookDepths = ORDER_BOOK_DEPTHS;
  private readonly chartResetSubject = new BehaviorSubject<number>(0);
  readonly chartReset$ = this.chartResetSubject.asObservable();
  readonly freshnessTick$ = timer(0, 1000).pipe(
    map(() => true),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly marketView$ = combineLatest([this.context$, this.selectedMarketSubject]).pipe(
    switchMap(([contextView, marketId]) => {
      if (contextView.status !== 'ready' || marketId === null) {
        return of<DecisionWorkspaceMarketView>({ status: 'none' });
      }

      if (!contextView.context.eligibleMarketIds.includes(marketId)) {
        return of<DecisionWorkspaceMarketView>({ status: 'ineligible' });
      }

      return this.marketService.findById(marketId).pipe(
        map((market) =>
          market.marketState.tradable
            ? { status: 'loaded' as const, market }
            : { status: 'unavailable' as const },
        ),
        catchError(() => of<DecisionWorkspaceMarketView>({ status: 'error' })),
        startWith<DecisionWorkspaceMarketView>({ status: 'loading' }),
      );
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly trendContext$ = combineLatest([this.marketView$, this.selectedMarketSubject]).pipe(
    switchMap(([marketView, selectedMarketId]) => {
      if (selectedMarketId === null) {
        return of<DecisionWorkspaceTrendContextView>({ status: 'none' });
      }

      if (marketView.status === 'loading') {
        return of<DecisionWorkspaceTrendContextView>({ status: 'loading' });
      }

      if (
        marketView.status === 'none' ||
        marketView.status === 'ineligible' ||
        marketView.status === 'unavailable'
      ) {
        return of<DecisionWorkspaceTrendContextView>({ status: 'none' });
      }

      if (marketView.status === 'error') {
        return of<DecisionWorkspaceTrendContextView>({
          status: 'unavailable',
          message: 'The selected market context is unavailable.',
        });
      }

      if (marketView.market.marketId !== selectedMarketId) {
        return of<DecisionWorkspaceTrendContextView>({ status: 'loading' });
      }

      return this.trendContextService.findTrendContext(selectedMarketId).pipe(
        map((readModel) => ({ status: 'loaded' as const, readModel })),
        catchError(() =>
          of<DecisionWorkspaceTrendContextView>({
            status: 'unavailable',
            message: 'Trend Context is temporarily unavailable.',
          }),
        ),
        startWith<DecisionWorkspaceTrendContextView>({ status: 'loading' }),
      );
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  private readonly selectedMarket$ = this.marketView$.pipe(
    map((view) => (view.status === 'loaded' ? view.market : null)),
    distinctUntilChanged((previous, current) => previous?.marketId === current?.marketId),
    tap((market) => {
      if (market === null) {
        this.clearActiveSubscriptions().subscribe();
      }
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  /** The candles of an interruption never arrive in the live data, so the history is read again after it. */
  private readonly historyRequests = new BehaviorSubject<void>(undefined);

  readonly ohlcHistory$ = combineLatest([
    this.selectedMarket$,
    this.selectedTimeframe$,
    this.historyRequests,
  ]).pipe(
    switchMap(([market, timeframe]) => {
      if (market === null) {
        return of<HistoryView<OhlcEvent[]>>({ status: 'loading', data: [] });
      }

      return this.marketService.findOhlcHistory(market.marketId, timeframe.interval, 200).pipe(
        map((data) => ({ status: 'loaded' as const, data })),
        catchError(() => of<HistoryView<OhlcEvent[]>>({ status: 'error', data: [] })),
        startWith<HistoryView<OhlcEvent[]>>({ status: 'loading', data: [] }),
      );
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly ticker$ = this.selectedMarket$.pipe(
    switchMap((market) =>
      market === null
        ? of<StreamView<TickerEvent>>({ status: 'waiting' })
        : this.tickerStream(market),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly ohlc$ = combineLatest([this.selectedMarket$, this.selectedTimeframe$]).pipe(
    switchMap(([market, timeframe]) =>
      market === null
        ? of<StreamView<OhlcEvent>>({ status: 'waiting' })
        : this.ohlcStream(market, timeframe),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly orderBook$ = combineLatest([this.selectedMarket$, this.selectedOrderBookDepth$]).pipe(
    switchMap(([market, depth]) =>
      market === null
        ? of<StreamView<OrderBookSnapshot>>({ status: 'waiting' })
        : market.provider === 'CTRADER'
          ? of<StreamView<OrderBookSnapshot>>({ status: 'error' })
          : this.orderBookStream(market, depth),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly recentTrades$ = this.selectedMarket$.pipe(
    switchMap((market) =>
      market === null
        ? of<StreamView<RecentTradesSnapshot>>({ status: 'waiting' })
        : market.provider === 'CTRADER'
          ? of<StreamView<RecentTradesSnapshot>>({ status: 'error' })
          : this.recentTradesStream(market),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly workspaceContext$: Observable<WorkspaceContextView> = combineLatest([
    this.accounts$,
    this.context$,
    this.marketView$,
    this.ticker$,
    this.opportunitySubject,
    // A price becomes old while nothing new arrives.
    interval(MARKET_FRESHNESS_CHECK_MS).pipe(startWith(0)),
  ]).pipe(
    map(([accounts, context, marketView, ticker, opportunity]) => {
      const accountState: WorkspaceContextView['accountState'] =
        context.status === 'ready'
          ? 'selected'
          : context.status === 'loading'
            ? 'loading'
            : context.status === 'error'
              ? 'error'
              : accounts.status === 'error'
                ? 'error'
                : accounts.status === 'loading'
                  ? 'loading'
                  : 'unavailable';
      const marketState: WorkspaceContextView['marketState'] =
        marketView.status === 'none'
          ? 'unselected'
          : marketView.status === 'loaded'
            ? 'ready'
            : marketView.status === 'ineligible'
              ? 'ineligible'
              : marketView.status === 'unavailable'
                ? 'not-tradable'
                : marketView.status;
      const freshness: WorkspaceContextView['freshness'] =
        ticker.status === 'live'
          ? this.marketFreshness(ticker, ticker.data.occurredAt)
          : 'UNAVAILABLE';
      const workflowStage = this.workspaceWorkflowStage(
        accountState,
        context.status,
        marketState,
        opportunity,
      );

      return {
        account: context.status === 'ready' ? context.context.account : null,
        accountState,
        market: marketView.status === 'loaded' ? marketView.market : null,
        marketState,
        opportunity,
        freshness,
        workflowStage,
        nextAction: this.workspaceNextAction(workflowStage),
      };
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  constructor() {
    this.route.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((params) => {
      const accountId = params.get('accountId');
      const marketId = params.get('marketId');
      const opportunityId = params.get('opportunityId');
      this.pendingOpportunityId = opportunityId;
      this.pendingOpportunityMarketId = marketId;

      const marketContextChanged =
        this.opportunity !== null && marketId !== null && this.opportunity.marketId !== marketId;
      const opportunityContextChanged =
        opportunityId !== this.opportunity?.id || marketContextChanged;

      if (opportunityId === null || marketContextChanged) {
        this.cancelOpportunityPreparation();
        this.opportunityRequestCancelSubject.next();
        this.opportunity = null;
        this.opportunityDecision = null;
        this.opportunitySubject.next(null);
        this.opportunityError = marketContextChanged;
        this.opportunityRequestKey = null;
        this.opportunityRequestInFlight = false;
      }

      if (opportunityId !== null && opportunityContextChanged && !marketContextChanged) {
        if (this.opportunityRequestKey !== opportunityId) {
          this.cancelOpportunityPreparation();
          this.opportunityRequestCancelSubject.next();
          this.opportunity = null;
          this.opportunityDecision = null;
          this.opportunitySubject.next(null);
          this.opportunityError = false;
          this.opportunityRequestKey = opportunityId;
          this.opportunityRequestInFlight = false;
        }

        if (
          this.opportunityRequestKey === opportunityId &&
          this.opportunity === null &&
          !this.opportunityRequestInFlight
        ) {
          const requestKey = opportunityId;
          this.opportunityRequestInFlight = true;
          this.opportunityService
            .findById(opportunityId)
            .pipe(
              takeUntil(this.opportunityRequestCancelSubject),
              takeUntilDestroyed(this.destroyRef),
            )
            .subscribe({
              next: (opportunity) => {
                if (this.opportunityRequestKey === requestKey) {
                  this.opportunityRequestInFlight = false;
                  if (
                    this.pendingOpportunityMarketId === null ||
                    opportunity.marketId === this.pendingOpportunityMarketId
                  ) {
                    this.opportunity = opportunity;
                    this.opportunitySubject.next(opportunity);
                  } else {
                    this.opportunity = null;
                    this.opportunityError = true;
                    this.opportunitySubject.next(null);
                  }
                }
              },
              error: () => {
                if (this.opportunityRequestKey === requestKey) {
                  this.opportunityRequestInFlight = false;
                  this.opportunityError = true;
                  this.opportunitySubject.next(null);
                }
              },
            });
        }
      }

      if (accountId !== this.selectedAccountId) {
        this.cancelOpportunityPreparation();
        const marketToRestore = this.selectedAccountId === null ? marketId : null;
        this.selectedAccountId = accountId;
        this.selectedMarketId = null;
        this.manualTradeOpen = false;
        this.opportunityDecision = null;
        this.showTrendContextDetails = false;
        this.dashboardAccountSubject.next(accountId);
        this.clearActiveSubscriptions().subscribe(() => {
          this.selectedMarketSubject.next(null);
          this.selectedAccountSubject.next(accountId);
          if (marketToRestore !== null) {
            this.selectedMarketId = marketToRestore;
            this.selectedMarketSubject.next(marketToRestore);
          }
        });
        return;
      }

      if (marketId !== this.selectedMarketId) {
        this.cancelOpportunityPreparation();
        this.selectedMarketId = marketId;
        this.manualTradeOpen = false;
        this.opportunityDecision = null;
        this.showTrendContextDetails = false;
        this.clearActiveSubscriptions().subscribe(() => this.selectedMarketSubject.next(marketId));
      }
    });

    this.destroyRef.onDestroy(() => {
      this.clearActiveSubscriptions().subscribe();
    });
  }

  selectAccount(accountId: string): void {
    this.cancelOpportunityPreparation();
    const preserveContext = this.selectedAccountId === null || this.selectedAccountId === accountId;
    const marketIdToRestore = preserveContext ? this.selectedMarketId : null;
    const opportunityIdToRestore = this.opportunity?.id ?? this.pendingOpportunityId;
    this.selectedAccountId = accountId || null;
    this.selectedMarketId = null;
    this.manualTradeOpen = false;
    this.opportunityDecision = null;
    this.showTrendContextDetails = false;
    this.dashboardAccountSubject.next(accountId || null);
    this.clearActiveSubscriptions().subscribe(() => {
      this.selectedMarketSubject.next(null);
      this.selectedAccountSubject.next(accountId || null);
      if (marketIdToRestore !== null) {
        this.selectedMarketId = marketIdToRestore;
        this.selectedMarketSubject.next(marketIdToRestore);
      }
    });
    void this.router.navigate([], {
      queryParams: {
        accountId: accountId || null,
        marketId: marketIdToRestore,
        opportunityId: opportunityIdToRestore,
      },
      queryParamsHandling: 'merge',
    });
  }

  refreshAccounts(): void {
    this.cancelOpportunityPreparation();
    this.selectedAccountId = null;
    this.selectedMarketId = null;
    this.manualTradeOpen = false;
    this.opportunityDecision = null;
    this.showTrendContextDetails = false;
    this.opportunityRequestKey = null;
    this.dashboardAccountSubject.next(null);
    this.clearActiveSubscriptions().subscribe(() => {
      this.selectedMarketSubject.next(null);
      this.selectedAccountSubject.next(null);
    });
    void this.router.navigate([], {
      queryParams: { accountId: null, marketId: null },
      queryParamsHandling: 'merge',
    });
    this.accountsRefreshSubject.next();
  }

  selectMarket(marketId: string, context: DecisionContextResponse): void {
    if (!context.eligibleMarketIds.includes(marketId)) {
      return;
    }

    this.activateMarket(marketId);
    void this.router.navigate([], {
      queryParams: { marketId },
      queryParamsHandling: 'merge',
    });
  }

  selectNavigatorOpportunity(
    opportunity: OpportunityResponse,
    context: DecisionContextResponse,
  ): void {
    const marketId = opportunity.marketId;
    if (marketId === null || marketId === undefined) {
      return;
    }

    if (!context.eligibleMarketIds.includes(marketId)) {
      return;
    }

    this.activateMarket(marketId);
    void this.router.navigate([], {
      queryParams: { marketId, opportunityId: opportunity.id },
      queryParamsHandling: 'merge',
    });
  }

  private activateMarket(marketId: string): void {
    this.cancelOpportunityPreparation();
    this.selectedMarketId = marketId;
    this.manualTradeOpen = false;
    this.opportunityDecision = null;
    this.showTrendContextDetails = false;
    this.clearActiveSubscriptions().subscribe(() => this.selectedMarketSubject.next(marketId));
  }

  openManualTrade(): void {
    if (this.selectedAccountId === null || this.selectedMarketId === null) {
      return;
    }

    this.manualTradeOpen = true;
  }

  prepareFromOpportunity(): void {
    if (
      this.opportunity === null ||
      this.selectedAccountId === null ||
      !this.canPrepareOpportunity()
    ) {
      return;
    }

    this.opportunityDecision = null;
    this.opportunityPreparing = true;
    this.opportunityPreparationError = false;
    this.opportunityNoTradeError = false;
    const preparationKey = `${this.opportunity.id}:${this.selectedAccountId}:${this.selectedMarketId}`;
    this.opportunityPreparationKey = preparationKey;
    this.tradePlanService
      .createFromOpportunity(
        this.opportunity.id,
        this.opportunity.version,
        this.selectedAccountId,
        `${this.opportunity.id}:${this.selectedAccountId}`,
      )
      .pipe(takeUntil(this.opportunityPreparationCancelSubject))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (created) => {
          if (this.opportunityPreparationKey !== preparationKey) {
            return;
          }

          this.opportunityPreparing = false;
          void this.router.navigate([
            '/trade-planning',
            'plans',
            created.tradePlanId,
            'versions',
            created.tradePlanVersion,
          ]);
        },
        error: (error: unknown) => {
          if (this.opportunityPreparationKey === preparationKey) {
            this.opportunityActionMessage = errorMessage(
              error,
              'Le plan n’a pas pu être préparé. Réessayez plus tard.',
            );
            this.opportunityPreparing = false;
            this.opportunityPreparationError = true;
          }
        },
      });
  }

  chooseNoTrade(): void {
    if (this.opportunity === null || this.selectedAccountId === null) {
      return;
    }
    const thesis = this.opportunity.thesis;
    if (
      thesis === null ||
      thesis === undefined ||
      this.opportunity.marketThesis === null ||
      this.opportunity.marketThesis === undefined
    ) {
      this.opportunityActionMessage =
        'Cette opportunité est incomplète. La décision de ne pas trader n’est pas enregistrée.';
      this.opportunityNoTradeError = true;
      return;
    }
    this.opportunityNoTradeError = false;
    this.tradePlanService
      .recordNoTrade(
        this.selectedAccountId,
        this.opportunity.id,
        this.opportunity.version,
        this.opportunity.marketThesis.thesisId,
        this.opportunity.marketThesis.thesisVersion,
        `no-trade:${this.opportunity.id}:${this.opportunity.version}:${this.selectedAccountId}`,
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => (this.opportunityDecision = 'NO_TRADE'),
        error: (error: unknown) => {
          this.opportunityActionMessage = `${errorMessage(
            error,
            'La demande n’a pas abouti.',
          )} La décision de ne pas trader n’est pas enregistrée.`;
          this.opportunityNoTradeError = true;
        },
      });
  }

  opportunityValidity(): OpportunityValidity {
    if (this.opportunity === null) {
      return 'UNKNOWN';
    }

    if (this.opportunity.status === 'EXPIRED') {
      return 'EXPIRED';
    }

    if (this.opportunity.status !== 'ACTIVE') {
      return 'NON_ACTIONABLE';
    }

    const now = Date.now();
    const validFrom = Date.parse(this.opportunity.validFrom);
    const validUntil =
      this.opportunity.validUntil === null ? null : Date.parse(this.opportunity.validUntil);

    if (!Number.isFinite(validFrom) || (validUntil !== null && !Number.isFinite(validUntil))) {
      return 'UNKNOWN';
    }

    if (now < validFrom) {
      return 'NOT_YET_VALID';
    }

    if (validUntil !== null && now >= validUntil) {
      return 'EXPIRED';
    }

    return 'VALID';
  }

  canPrepareOpportunity(): boolean {
    return (
      this.opportunity?.status === 'ACTIVE' &&
      this.opportunityValidity() === 'VALID' &&
      this.opportunity.thesis?.state === 'CANDIDATE' &&
      typeof this.opportunity.thesis.id === 'string' &&
      this.opportunity.thesis.id.length > 0 &&
      this.opportunity.thesis.version >= 1 &&
      this.opportunity.marketThesis !== null &&
      this.opportunity.marketThesis !== undefined
    );
  }

  private cancelOpportunityPreparation(): void {
    this.opportunityPreparationCancelSubject.next();
    this.opportunityPreparationKey = null;
    this.opportunityPreparing = false;
    this.opportunityPreparationError = false;
    this.opportunityNoTradeError = false;
  }

  closeManualTrade(): void {
    this.manualTradeOpen = false;
  }

  manualReferencePrice(view: StreamView<TickerEvent> | null): number | null {
    const freshness =
      view?.status === 'live' ? this.marketFreshness(view, view.data.occurredAt) : 'UNAVAILABLE';
    if (
      view?.status !== 'live' ||
      (freshness !== 'LIVE' && freshness !== 'RECENT') ||
      !Number.isFinite(view.data.last)
    ) {
      return null;
    }

    return view.data.last;
  }

  selectOhlcInterval(timeframe: OhlcTimeframe): void {
    if (this.selectedTimeframeSubject.value.minutes === timeframe.minutes) {
      return;
    }

    this.selectedTimeframeSubject.next(timeframe);
  }

  selectOrderBookDepth(depth: OrderBookDepth): void {
    if (this.selectedOrderBookDepthSubject.value === depth) {
      return;
    }

    this.selectedOrderBookDepthSubject.next(depth);
  }

  liveCandle(view: StreamView<OhlcEvent> | null): OhlcEvent | null {
    return view?.status === 'live' ? view.data : null;
  }

  roleAssessment(
    assessment: TrendContextAssessment | null,
    role: string,
  ): TrendContextTimeframeAssessment | null {
    return assessment?.timeframes[role as TrendContextRole] ?? null;
  }

  valueOrUnavailable(value: string | number | null | undefined): string | number {
    return value ?? 'Unavailable';
  }

  marketFreshness<T>(view: StreamView<T> | null, occurredAt: string | null): MarketFreshness {
    if (view?.status !== 'live' || occurredAt === null) {
      return 'UNAVAILABLE';
    }

    const age = Date.now() - Date.parse(occurredAt);
    if (!Number.isFinite(age)) {
      return 'UNAVAILABLE';
    }

    if (age <= MARKET_FRESHNESS_LIVE_MS) {
      return 'LIVE';
    }

    if (age <= MARKET_FRESHNESS_RECENT_MS) {
      return 'RECENT';
    }

    return 'STALE';
  }

  private workspaceWorkflowStage(
    accountState: WorkspaceContextView['accountState'],
    contextStatus: DecisionWorkspaceContextView['status'],
    marketState: WorkspaceContextView['marketState'],
    opportunity: OpportunityResponse | null,
  ): WorkspaceContextView['workflowStage'] {
    if (accountState === 'loading' || accountState === 'error') {
      return 'Resolve account context';
    }

    if (accountState !== 'selected' || contextStatus === 'select-account') {
      return 'Select account';
    }

    if (contextStatus === 'loading' || contextStatus === 'error') {
      return 'Resolve account context';
    }

    if (marketState !== 'ready') {
      return 'Select market';
    }

    if (opportunity !== null) {
      return 'Review opportunity';
    }

    return 'Prepare Trade Plan';
  }

  private workspaceNextAction(workflowStage: WorkspaceContextView['workflowStage']): string {
    switch (workflowStage) {
      case 'Select account':
        return 'Select an account';
      case 'Resolve account context':
        return 'Wait for authoritative context';
      case 'Select market':
        return 'Choose an eligible market';
      case 'Review opportunity':
        return 'Review evidence before preparation';
      case 'Prepare Trade Plan':
        return 'Review the proposal before acceptance';
    }
  }

  private tickerStream(market: MarketResponse): Observable<StreamView<TickerEvent>> {
    const request: MarketStreamRequest = {
      type: MarketStreamType.TICKER,
      parameters: null,
    };

    return keepLive<StreamView<TickerEvent>, StreamView<TickerEvent>>(
      () =>
        this.unsubscribePrevious(this.activeTickerSubscription).pipe(
          tap(() => (this.activeTickerSubscription = null)),
          switchMap(() => this.marketService.subscribe(market.marketId, request)),
          tap(() => (this.activeTickerSubscription = { marketId: market.marketId, request })),
          switchMap(() =>
            this.marketDataStreamService.streamTicker(market.symbol, market.marketId),
          ),
          map((data) => ({ status: 'live' as const, data })),
        ),
      { status: 'error' },
    ).pipe(startWith<StreamView<TickerEvent>>({ status: 'waiting' }));
  }

  private ohlcStream(
    market: MarketResponse,
    timeframe: OhlcTimeframe,
  ): Observable<StreamView<OhlcEvent>> {
    const request: MarketStreamRequest = {
      type: MarketStreamType.OHLC,
      parameters: { interval: timeframe.minutes, depth: 0 },
    };
    this.chartResetSubject.next(this.chartResetSubject.value + 1);
    let interrupted = false;

    return keepLive<StreamView<OhlcEvent>, StreamView<OhlcEvent>>(
      () =>
        this.unsubscribePrevious(this.activeOhlcSubscription).pipe(
          tap(() => (this.activeOhlcSubscription = null)),
          switchMap(() => this.marketService.subscribe(market.marketId, request)),
          tap(() => {
            this.activeOhlcSubscription = { marketId: market.marketId, request };
            if (interrupted) this.historyRequests.next();
            interrupted = false;
          }),
          switchMap(() =>
            this.marketDataStreamService.streamOhlc(
              market.marketId,
              market.symbol,
              timeframe.minutes,
            ),
          ),
          map((data) => ({ status: 'live' as const, data })),
        ),
      { status: 'error' },
    ).pipe(
      tap((view) => (interrupted ||= view.status === 'error')),
      startWith<StreamView<OhlcEvent>>({ status: 'waiting' }),
    );
  }

  private orderBookStream(
    market: MarketResponse,
    depth: OrderBookDepth,
  ): Observable<StreamView<OrderBookSnapshot>> {
    const request: MarketStreamRequest = {
      type: MarketStreamType.ORDER_BOOK,
      parameters: { interval: null, depth },
    };

    return keepLive<StreamView<OrderBookSnapshot>, StreamView<OrderBookSnapshot>>(
      () =>
        this.unsubscribePrevious(this.activeOrderBookSubscription).pipe(
          tap(() => (this.activeOrderBookSubscription = null)),
          switchMap(() => this.marketService.subscribe(market.marketId, request)),
          tap(() => (this.activeOrderBookSubscription = { marketId: market.marketId, request })),
          switchMap(() =>
            this.marketDataStreamService.streamOrderBook(market.marketId, market.symbol, depth),
          ),
          map((data) => ({ status: 'live' as const, data })),
        ),
      { status: 'error' },
    ).pipe(startWith<StreamView<OrderBookSnapshot>>({ status: 'waiting' }));
  }

  private recentTradesStream(market: MarketResponse): Observable<StreamView<RecentTradesSnapshot>> {
    const request: MarketStreamRequest = {
      type: MarketStreamType.TRADES,
      parameters: null,
    };

    return keepLive<StreamView<RecentTradesSnapshot>, StreamView<RecentTradesSnapshot>>(
      () =>
        this.unsubscribePrevious(this.activeRecentTradesSubscription).pipe(
          tap(() => (this.activeRecentTradesSubscription = null)),
          switchMap(() => this.marketService.subscribe(market.marketId, request)),
          tap(() => (this.activeRecentTradesSubscription = { marketId: market.marketId, request })),
          switchMap(() =>
            this.marketDataStreamService.streamRecentTrades(market.marketId, market.symbol),
          ),
          map((data) => ({ status: 'live' as const, data })),
        ),
      { status: 'error' },
    ).pipe(startWith<StreamView<RecentTradesSnapshot>>({ status: 'waiting' }));
  }

  private unsubscribePrevious(subscription: ActiveSubscription | null): Observable<void> {
    if (subscription === null) {
      return of(undefined);
    }

    return this.marketService
      .unsubscribe(subscription.marketId, subscription.request)
      .pipe(catchError(() => of(undefined)));
  }

  private clearActiveSubscriptions(): Observable<void> {
    const activeSubscriptions = [
      this.activeTickerSubscription,
      this.activeOhlcSubscription,
      this.activeOrderBookSubscription,
      this.activeRecentTradesSubscription,
    ].filter((subscription): subscription is ActiveSubscription => subscription !== null);

    const cleanup$ =
      activeSubscriptions.length === 0
        ? of(undefined)
        : forkJoin(
            activeSubscriptions.map((subscription) => this.unsubscribePrevious(subscription)),
          ).pipe(map(() => undefined));

    return cleanup$.pipe(
      tap(() => {
        this.activeTickerSubscription = null;
        this.activeOhlcSubscription = null;
        this.activeOrderBookSubscription = null;
        this.activeRecentTradesSubscription = null;
      }),
    );
  }
}

type OhlcTimeframe = (typeof OHLC_TIMEFRAMES)[number];
type OrderBookDepth = (typeof ORDER_BOOK_DEPTHS)[number];

interface ActiveSubscription {
  marketId: string;
  request: MarketStreamRequest;
}

const OHLC_TIMEFRAMES = [
  { label: '1m', minutes: 1, interval: OhlcInterval.ONE_MINUTE },
  { label: '5m', minutes: 5, interval: OhlcInterval.FIVE_MINUTES },
  { label: '15m', minutes: 15, interval: OhlcInterval.FIFTEEN_MINUTES },
  { label: '30m', minutes: 30, interval: OhlcInterval.THIRTY_MINUTES },
  { label: '1h', minutes: 60, interval: OhlcInterval.ONE_HOUR },
  { label: '4h', minutes: 240, interval: OhlcInterval.FOUR_HOURS },
  { label: '1d', minutes: 1440, interval: OhlcInterval.ONE_DAY },
] as const;

const ORDER_BOOK_DEPTHS = [10, 25] as const;
const MARKET_FRESHNESS_LIVE_MS = 15_000;
const MARKET_FRESHNESS_RECENT_MS = 60_000;
const MARKET_FRESHNESS_CHECK_MS = 5_000;
