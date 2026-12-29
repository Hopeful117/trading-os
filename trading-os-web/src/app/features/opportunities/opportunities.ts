import { AsyncPipe, DatePipe, DecimalPipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  map,
  Observable,
  of,
  shareReplay,
  startWith,
  Subject,
  switchMap,
  tap,
} from 'rxjs';

import { MarketResponse, marketProductTypeLabel } from '../../core/models/market-response';
import { ChallengeReadiness } from '../../core/models/decision-context.model';
import { DecisionContextService } from '../../core/services/decision-context.service';
import { OpportunityResponse } from '../../core/models/opportunity.model';
import { MarketService } from '../../core/services/market.service';
import { OpportunityService } from '../../core/services/opportunity.service';
import { TradePreparationFailure } from '../../core/utils/trade-flow-error';
import { PassiveAwarenessFeed } from './awareness-feed/passive-awareness-feed';
import { StrategyNotice } from '../../shared/strategy-notice/strategy-notice';
import { ScanPanel } from './scan-panel/scan-panel';

export type OpportunitiesTab = 'active' | 'awareness';

export type OpportunitiesView =
  | { status: 'loading' }
  | { status: 'error' }
  | { status: 'loaded'; opportunities: OpportunityResponse[] };

@Component({
  selector: 'app-opportunities',
  imports: [AsyncPipe, DatePipe, DecimalPipe, ScanPanel, PassiveAwarenessFeed, StrategyNotice],
  templateUrl: './opportunities.html',
  styleUrl: './opportunities.scss',
})
export class Opportunities {
  private readonly opportunityService = inject(OpportunityService);
  private readonly marketService = inject(MarketService);
  private readonly decisionContextService = inject(DecisionContextService);
  private readonly router = inject(Router);

  activeTab = signal<OpportunitiesTab>('active');

  selectedAccountId = '';
  openingOpportunityId: string | null = null;
  preparationErrors: Record<string, TradePreparationFailure> = {};

  private readonly refreshSubject = new Subject<void>();
  private readonly refresh$ = this.refreshSubject.pipe(startWith(undefined));
  private readonly accountSelectionSubject = new BehaviorSubject<string>('');

  readonly readinessFailed = signal(false);
  readonly marketsFailed = signal(false);

  readonly readiness$: Observable<ChallengeReadiness | null> = this.accountSelectionSubject.pipe(
    tap(() => this.readinessFailed.set(false)),
    switchMap((accountId) =>
      accountId
        ? this.decisionContextService.resolve(accountId).pipe(
            map((context) => context.readiness ?? null),
            catchError(() => {
              this.readinessFailed.set(true);
              return of(null);
            }),
          )
        : of(null),
    ),
    startWith(null),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly marketsById$: Observable<Map<string, MarketResponse>> = this.marketService
    .findAll()
    .pipe(
      map((markets) => new Map(markets.map((market) => [market.marketId, market]))),
      catchError(() => {
        this.marketsFailed.set(true);
        return of(new Map<string, MarketResponse>());
      }),
      startWith(new Map<string, MarketResponse>()),
      shareReplay({ bufferSize: 1, refCount: true }),
    );

  readonly view$ = this.refresh$.pipe(
    switchMap(() =>
      this.opportunityService.findActive().pipe(
        map((opportunities) => ({ status: 'loaded' as const, opportunities })),
        catchError(() => of({ status: 'error' as const })),
        startWith({ status: 'loading' as const }),
      ),
    ),
    shareReplay({
      bufferSize: 1,
      refCount: true,
    }),
  );

  openOpportunity(opportunity: OpportunityResponse): void {
    const accountId = this.selectedAccountId || opportunity.accountId || '';
    void this.router.navigate(['/decision-workspace'], {
      queryParams: {
        opportunityId: opportunity.id,
        opportunityVersion: opportunity.version,
        marketId: opportunity.marketId,
        ...(accountId ? { accountId } : {}),
      },
    });
  }

  accountSelected(accountId: string): void {
    this.selectedAccountId = accountId;
    this.accountSelectionSubject.next(accountId);
  }

  refreshOpportunities(): void {
    this.refreshSubject.next();
  }

  metricEntries(failure: TradePreparationFailure): [string, number][] {
    return Object.entries(failure.metrics) as [string, number][];
  }

  safeList<T>(value: T[] | undefined): T[] {
    return value ?? [];
  }

  hasValidThesis(thesis: OpportunityResponse['thesis']): boolean {
    return (
      thesis !== null &&
      thesis !== undefined &&
      typeof thesis.id === 'string' &&
      thesis.id.length > 0 &&
      thesis.version >= 1 &&
      (thesis.state === 'NO_TRADE' || thesis.state === 'WATCH' || thesis.state === 'CANDIDATE')
    );
  }

  marketProductType(
    marketId: string | null | undefined,
    marketsById: Map<string, MarketResponse>,
  ): string {
    return marketProductTypeLabel(marketId ? marketsById.get(marketId)?.productType : undefined);
  }
}
