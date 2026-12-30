import { AsyncPipe, DatePipe, DecimalPipe, NgTemplateOutlet } from '@angular/common';
import { Component, inject, OnDestroy } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  catchError,
  EMPTY,
  expand,
  finalize,
  forkJoin,
  map,
  merge,
  Observable,
  of,
  shareReplay,
  startWith,
  Subject,
  switchMap,
  timer,
  takeWhile,
  take,
  tap,
} from 'rxjs';

import {
  RiskDecisionResponse,
  TradePlanAgentPreparation,
  TradePlanClientDecision,
  TradePlanResponse,
  TradeScenarioProjection,
} from '../../../core/models/trade-plan.model';
import {
  ExecutionDto,
  ExecutionStatus,
  isTerminal,
  shouldPoll,
} from '../../../core/models/execution.model';
import { TradePlanService } from '../../../core/services/trade-plan.service';
import { Account } from '../../../core/models/account.model';
import { ExecutionService } from '../../../core/services/execution.service';
import { AccountService } from '../../../core/services/account.service';
import { BrokerAccountService } from '../../../core/services/broker-account.service';
import { CTRADER_PROVIDER_REGISTRATION_REFERENCE } from '../../../core/models/broker-account.model';
import { MarketService } from '../../../core/services/market.service';
import { MarketResponse, marketProductTypeLabel } from '../../../core/models/market-response';
import { OhlcEvent } from '../../../core/models/ohlc-event.model';
import { OhlcInterval } from '../../../core/models/ohlc-interval';
import { TickerEvent } from '../../../core/models/ticker-event.model';
import { MarketDataStreamService } from '../../../core/services/market-data-stream.service';
import { MarketStreamRequest } from '../../../core/models/market-stream-request';
import { MarketStreamType } from '../../../core/models/market-stream-type';
import { newIdempotencyKey } from '../../../core/utils/idempotency-key';
import { keepLive } from '../../../core/utils/keep-live';
import { beyondEntryPriceLimit, LivePrice, PlanLivePrice } from './plan-live-price';
import { PlanStrategyNotice } from './plan-strategy-notice';
import { MarketChartComponent } from '../../markets/market-chart-component/market-chart-component';
import { durationText } from '../../../core/utils/duration-text';
import { accountRefreshErrorMessage } from '../../../core/utils/trade-flow-error';
import { errorMessage, mayHaveBeenSent, serviceRefusal } from '../../../core/utils/service-refusal';
import {
  calculateMarketSpread,
  formatMarketPrice,
  marketPricePrecision,
} from '../../../core/utils/market-price';

export type PlanView =
  | { status: 'loading' }
  | {
      status: 'error';
      message: string;
      retryable: boolean;
      plan?: TradePlanResponse;
      retryAction?:
        | 'ACCEPT'
        | 'ACCEPT_AND_EVALUATE_RISK'
        | 'REJECT'
        | 'RISK'
        | 'EXECUTE'
        | 'AUTHORIZED_EXECUTE'
        | 'RETRY'
        | 'RETRY_T1'
        | 'RECONCILE'
        | 'CHECK';
      /** Replaces the title that follows from the failed action. */
      title?: string;
      execution?: ExecutionDto;
      decision?: RiskDecisionResponse;
    }
  | {
      status: 'proposal';
      plan: TradePlanResponse;
      projection?: TradeScenarioProjection | null;
      projectionFailure?: boolean;
      market?: MarketResponse;
      candles?: OhlcEvent[];
    }
  | { status: 'deciding' }
  | {
      status: 'accepted';
      plan: TradePlanResponse;
      storedRisk?: RiskDecisionResponse | null;
      storedRiskUnavailable?: boolean;
    }
  | { status: 'refreshingAccount' }
  | { status: 'evaluatingRisk' }
  | { status: 'rejected'; plan: TradePlanResponse }
  | { status: 'riskDecision'; plan: TradePlanResponse; decision: RiskDecisionResponse }
  | { status: 'executionReady'; plan: TradePlanResponse; decision: RiskDecisionResponse }
  | { status: 'authorizedExecution'; plan: TradePlanResponse; execution: ExecutionDto }
  | { status: 'executionSubmitting' }
  | { status: 'checkingOutcome' }
  | { status: 'executionPolling'; plan: TradePlanResponse; execution: ExecutionDto }
  | { status: 'executionResult'; plan: TradePlanResponse; execution: ExecutionDto }
  | { status: 'riskValidated'; plan: TradePlanResponse }
  | { status: 'readyToExecute'; plan: TradePlanResponse }
  | { status: 'executed'; plan: TradePlanResponse }
  | { status: 'expired'; plan: TradePlanResponse };

/** An execution, with the plan version it was created from. */
interface RecordedExecution {
  plan: TradePlanResponse;
  execution: ExecutionDto;
}

const ORDER_NOT_SENT = 'Aucun nouvel ordre envoyé';
const OUTCOME_UNKNOWN = 'Résultat de l’ordre inconnu';

const STATUS_LABELS: Record<ExecutionStatus, string> = {
  CREATED: 'Created',
  VALIDATED: 'Validated',
  SUBMISSION_IN_PROGRESS: 'Submitting to broker',
  SUBMISSION_OUTCOME_UNKNOWN: 'Submission outcome uncertain',
  RECONCILIATION_IN_PROGRESS: 'Checking broker status',
  COMPLETED: 'Accepted by broker',
  FAILED: 'Execution failed',
  RECOVERY_BLOCKED: 'Unable to confirm broker outcome',
  CANCELLED: 'Cancelled',
  EXPIRED: 'Expired',
  RISK_REVALIDATION_REJECTED: 'Execution rejected by risk revalidation',
  RISK_REVALIDATION_UNAVAILABLE: 'Risk revalidation unavailable',
};

const BROKER_ORDER_LABELS: Record<string, string> = {
  ACKNOWLEDGED: 'Acknowledged',
  PARTIALLY_FILLED: 'Partially filled',
  FILLED: 'Filled',
  REJECTED: 'Rejected',
  CANCELLED: 'Cancelled',
  UNKNOWN: 'Unknown',
};

@Component({
  selector: 'app-plan-page',
  imports: [
    AsyncPipe,
    DatePipe,
    DecimalPipe,
    NgTemplateOutlet,
    RouterLink,
    MarketChartComponent,
    PlanLivePrice,
    PlanStrategyNotice,
  ],
  templateUrl: './plan-page.html',
  styleUrl: './plan-page.scss',
})
export class PlanPage implements OnDestroy {
  private readonly route = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly tradePlanService = inject(TradePlanService);
  private readonly executionService = inject(ExecutionService);
  private readonly accountService = inject(AccountService);
  private readonly brokerAccountService = inject(BrokerAccountService);
  private readonly marketService = inject(MarketService);
  private readonly marketDataStreamService = inject(MarketDataStreamService);

  /** Plan prices keep every entered decimal: the trader re-reads them before execution. */
  readonly priceFormat = '1.2-10';

  readonly productTypeLabel = marketProductTypeLabel;
  readonly beyondLimit = beyondEntryPriceLimit;

  formatMarketPrice(value: number, market: MarketResponse | undefined): string {
    const precision = marketPricePrecision(market);
    return formatMarketPrice(value, precision);
  }

  marketSpread(bid: number, ask: number, market: MarketResponse | undefined): string {
    const precision = marketPricePrecision(market);
    return formatMarketPrice(calculateMarketSpread(bid, ask, precision), precision);
  }
  private readonly tickerRequest: MarketStreamRequest = {
    type: MarketStreamType.TICKER,
    parameters: null,
  };

  private readonly acceptSubject = new Subject<TradePlanResponse>();
  private readonly acceptAndEvaluateRiskSubject = new Subject<TradePlanResponse>();
  private readonly rejectSubject = new Subject<TradePlanResponse>();
  private readonly evaluateRiskSubject = new Subject<TradePlanResponse>();
  private readonly executeSubject = new Subject<{
    plan: TradePlanResponse;
    decision: RiskDecisionResponse;
  }>();
  private readonly authorizedExecutionSubject = new Subject<{
    plan: TradePlanResponse;
    execution: ExecutionDto;
  }>();
  private readonly retrySubject = new Subject<{
    executionId: string;
    plan: TradePlanResponse;
  }>();
  private readonly retryT1Subject = new Subject<{
    executionId: string;
    plan: TradePlanResponse;
  }>();
  private readonly reconcileSubject = new Subject<{
    executionId: string;
    plan: TradePlanResponse;
  }>();
  private readonly checkSubject = new Subject<{
    plan: TradePlanResponse;
    execution?: ExecutionDto;
  }>();
  private readonly reloadSubject = new Subject<void>();

  readonly view$: Observable<PlanView>;
  readonly busy$: Observable<boolean>;
  /** Only informs the trader: the page stays usable, and says so when it cannot be read. */
  readonly clientDecision$: Observable<
    (Partial<TradePlanClientDecision> & { unavailable?: boolean }) | null
  > = this.route.paramMap.pipe(
    take(1),
    switchMap((params) => {
      const planId = params.get('planId');
      return planId ? this.tradePlanService.getClientDecision(planId) : of(null);
    }),
    catchError(() => of({ unavailable: true })),
  );

  /** When it cannot be read, the page says so: the trader must not take the plan for their own. */
  readonly agentPreparation$: Observable<
    (Partial<TradePlanAgentPreparation> & { unavailable?: boolean }) | null
  > = this.route.paramMap.pipe(
    take(1),
    switchMap((params) => {
      const planId = params.get('planId');
      return planId ? this.tradePlanService.getAgentPreparation(planId) : of(null);
    }),
    catchError(() => of({ unavailable: true })),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  private readonly livePrices = new Map<string, Observable<LivePrice>>();
  private readonly accounts = new Map<string, Observable<Account>>();
  private readonly distanceKeepers = new Map<string, Observable<boolean>>();
  private readonly accountNames = new Map<string, Observable<string>>();
  private destroyed = false;
  private commandInFlight = false;

  constructor() {
    const plan$ = this.reloadSubject.pipe(
      startWith(void 0),
      switchMap(() =>
        this.route.paramMap.pipe(
          take(1),
          switchMap((params) => {
            const planId = params.get('planId');
            const version = Number(params.get('version'));
            if (!planId || isNaN(version)) {
              return of<PlanView>({
                status: 'error',
                message: 'La référence du plan n’est pas valide.',
                retryable: false,
              });
            }
            return this.tradePlanService.getPlan(planId, version).pipe(
              switchMap((plan) =>
                (this.route.queryParamMap ?? of(null)).pipe(
                  take(1),
                  switchMap((query) => this.loadPlanView(plan, query?.get('marketId') ?? null)),
                ),
              ),
              catchError((error: unknown) =>
                of<PlanView>({
                  status: 'error',
                  message: errorMessage(error, 'Le plan n’a pas pu être chargé.'),
                  retryable: true,
                }),
              ),
            );
          }),
        ),
      ),
      startWith<PlanView>({ status: 'loading' }),
    );

    const accept$ = this.acceptSubject.pipe(
      switchMap((plan) =>
        this.tradePlanService.decide(plan.id, plan.version, 'ACCEPT').pipe(
          tap((accepted) => this.keepAcceptedVersionInAddress(accepted)),
          map((updated) => this.toViewForPlan(updated)),
          catchError((error: unknown) =>
            of<PlanView>({
              status: 'error',
              message: errorMessage(error, 'La décision n’a pas pu être confirmée.'),
              retryable: true,
              plan,
              retryAction: 'ACCEPT',
            }),
          ),
          startWith<PlanView>({ status: 'deciding' }),
          finalize(() => (this.commandInFlight = false)),
        ),
      ),
    );

    const reject$ = this.rejectSubject.pipe(
      switchMap((plan) =>
        this.tradePlanService.decide(plan.id, plan.version, 'REJECT').pipe(
          map((updated) => this.toViewForPlan(updated)),
          catchError((error: unknown) =>
            of<PlanView>({
              status: 'error',
              message: errorMessage(error, 'La décision n’a pas pu être confirmée.'),
              retryable: true,
              plan,
              retryAction: 'REJECT',
            }),
          ),
          startWith<PlanView>({ status: 'deciding' }),
          finalize(() => (this.commandInFlight = false)),
        ),
      ),
    );

    const acceptAndEvaluateRisk$ = this.acceptAndEvaluateRiskSubject.pipe(
      switchMap((plan) =>
        this.tradePlanService.decide(plan.id, plan.version, 'ACCEPT').pipe(
          tap((accepted) => this.keepAcceptedVersionInAddress(accepted)),
          switchMap((accepted) => {
            const accountId = accepted.tradingAccountId;
            if (!accountId) {
              return of<PlanView>({
                status: 'error',
                message: 'Le plan accepté n’a pas de compte de trading.',
                retryable: false,
                plan: accepted,
              });
            }

            const evaluate = () =>
              this.tradePlanService
                .evaluateRisk(accepted.id, accepted.version, accountId, newIdempotencyKey())
                .pipe(
                  map((decision): PlanView =>
                    decision.approved
                      ? { status: 'executionReady', plan: accepted, decision }
                      : { status: 'riskDecision', plan: accepted, decision },
                  ),
                  catchError((error: unknown) =>
                    of<PlanView>({
                      status: 'error',
                      message: errorMessage(
                        error,
                        'Le plan est accepté, mais son risque n’a pas pu être évalué.',
                      ),
                      retryable: true,
                      plan: accepted,
                      retryAction: 'RISK',
                    }),
                  ),
                  startWith<PlanView>({ status: 'evaluatingRisk' }),
                );
            return this.withRecentAccountFacts(accepted, evaluate, { retryAction: 'RISK' });
          }),
          catchError((error: unknown) =>
            of<PlanView>({
              status: 'error',
              message: errorMessage(error, 'La décision n’a pas pu être confirmée.'),
              retryable: true,
              plan,
              retryAction: 'ACCEPT_AND_EVALUATE_RISK',
            }),
          ),
          startWith<PlanView>({ status: 'deciding' }),
          finalize(() => (this.commandInFlight = false)),
        ),
      ),
    );

    const evaluateRisk$ = this.evaluateRiskSubject.pipe(
      switchMap((plan) => {
        const accountId = plan.tradingAccountId;
        if (!accountId) {
          this.commandInFlight = false;
          return of<PlanView>({
            status: 'error',
            message: 'Le plan n’a pas de compte de trading.',
            retryable: false,
            plan,
          });
        }
        const evaluate = () =>
          this.tradePlanService
            .evaluateRisk(plan.id, plan.version, accountId, newIdempotencyKey())
            .pipe(
              map((decision): PlanView =>
                decision.approved
                  ? { status: 'executionReady', plan, decision }
                  : { status: 'riskDecision', plan, decision },
              ),
              catchError((error: unknown) =>
                of<PlanView>({
                  status: 'error',
                  message: errorMessage(error, 'L’évaluation du risque n’a pas pu être terminée.'),
                  retryable: true,
                  plan,
                  retryAction: 'RISK',
                }),
              ),
              startWith<PlanView>({ status: 'evaluatingRisk' }),
            );
        return this.withRecentAccountFacts(plan, evaluate, { retryAction: 'RISK' }).pipe(
          finalize(() => (this.commandInFlight = false)),
        );
      }),
    );

    const execute$ = this.executeSubject.pipe(
      switchMap(({ plan, decision }) => {
        const expiresAt = new Date(Date.now() + 3600_000).toISOString();
        const executionFlow = () =>
          this.executionService
            .validate(
              {
                tradePlanId: plan.id,
                tradePlanVersion: plan.version,
                evaluationId: decision.evaluationId,
                brokerAccountId: plan.tradingAccountId,
                expiresAt,
              },
              newIdempotencyKey(),
            )
            .pipe(
              switchMap((validated) =>
                this.executionService.execute(validated.id).pipe(
                  switchMap((execution) => this.pollOrResult(plan, execution)),
                  catchError((error: unknown) =>
                    of(this.submissionFailure(plan, validated, error)),
                  ),
                ),
              ),
              // Only the creation of the execution fails here. It sends nothing to the broker.
              catchError((error: unknown) => of(this.validationFailure(plan, decision, error))),
            );
        return this.withRecentAccountFacts(
          plan,
          () => executionFlow().pipe(startWith<PlanView>({ status: 'executionSubmitting' })),
          { retryAction: 'EXECUTE', decision },
        ).pipe(finalize(() => (this.commandInFlight = false)));
      }),
    );

    const authorizedExecution$ = this.authorizedExecutionSubject.pipe(
      switchMap(({ plan, execution }) =>
        this.withRecentAccountFacts(
          plan,
          () =>
            this.executionService.execute(execution.id).pipe(
              switchMap((updated) => this.pollOrResult(plan, updated)),
              catchError((error: unknown) => of(this.submissionFailure(plan, execution, error))),
            ),
          { retryAction: 'AUTHORIZED_EXECUTE', execution },
        ).pipe(finalize(() => (this.commandInFlight = false))),
      ),
    );

    const retry$ = this.retrySubject.pipe(
      switchMap(({ executionId, plan }) =>
        this.withRecentAccountFacts(
          plan,
          () =>
            this.executionService.retry(executionId).pipe(
              switchMap((execution) => this.pollOrResult(plan, execution)),
              catchError((error: unknown) =>
                of(this.submissionFailure(plan, { id: executionId } as ExecutionDto, error)),
              ),
              startWith<PlanView>({ status: 'executionSubmitting' }),
            ),
          { retryAction: 'RETRY', execution: { id: executionId } as ExecutionDto },
        ).pipe(finalize(() => (this.commandInFlight = false))),
      ),
    );

    const reconcile$ = this.reconcileSubject.pipe(
      switchMap(({ executionId, plan }) =>
        this.executionService.reconcile(executionId).pipe(
          switchMap((execution) => this.pollOrResult(plan, execution)),
          catchError((error: unknown) =>
            of<PlanView>({
              status: 'error',
              message: errorMessage(error, 'Le statut chez le broker n’a pas pu être vérifié.'),
              retryable: true,
              plan,
              retryAction: 'RECONCILE',
              execution: { id: executionId } as ExecutionDto,
            }),
          ),
          startWith<PlanView>({ status: 'executionSubmitting' }),
          finalize(() => (this.commandInFlight = false)),
        ),
      ),
    );

    const check$ = this.checkSubject.pipe(
      switchMap(({ plan, execution }) =>
        this.checkOutcome(plan, execution).pipe(
          startWith<PlanView>({ status: 'checkingOutcome' }),
          finalize(() => (this.commandInFlight = false)),
        ),
      ),
    );

    const retryT1$ = this.retryT1Subject.pipe(
      switchMap(({ executionId, plan }) =>
        this.withRecentAccountFacts(
          plan,
          () =>
            this.executionService.retryT1(executionId).pipe(
              switchMap((execution) => this.pollOrResult(plan, execution)),
              catchError((error: unknown) =>
                of(this.submissionFailure(plan, { id: executionId } as ExecutionDto, error)),
              ),
              startWith<PlanView>({ status: 'executionSubmitting' }),
            ),
          { retryAction: 'RETRY_T1', execution: { id: executionId } as ExecutionDto },
        ).pipe(finalize(() => (this.commandInFlight = false))),
      ),
    );

    this.view$ = merge(
      plan$,
      accept$,
      acceptAndEvaluateRisk$,
      reject$,
      evaluateRisk$,
      execute$,
      authorizedExecution$,
      retry$,
      reconcile$,
      retryT1$,
      check$,
    ).pipe(shareReplay({ bufferSize: 1, refCount: true }));

    this.busy$ = this.view$.pipe(
      map(
        (view) =>
          view.status === 'loading' ||
          view.status === 'checkingOutcome' ||
          view.status === 'deciding' ||
          view.status === 'refreshingAccount' ||
          view.status === 'evaluatingRisk' ||
          view.status === 'executionSubmitting',
      ),
    );
  }

  ngOnDestroy(): void {
    this.destroyed = true;
  }

  accept(plan: TradePlanResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.acceptSubject.next(plan);
  }

  acceptAndEvaluateRisk(plan: TradePlanResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.acceptAndEvaluateRiskSubject.next(plan);
  }

  reject(plan: TradePlanResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.rejectSubject.next(plan);
  }

  evaluateRisk(plan: TradePlanResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.evaluateRiskSubject.next(plan);
  }

  execute(plan: TradePlanResponse, decision: RiskDecisionResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.executeSubject.next({ plan, decision });
  }

  executeAuthorized(plan: TradePlanResponse, execution: ExecutionDto): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.authorizedExecutionSubject.next({ plan, execution });
  }

  retry(executionId: string, plan: TradePlanResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.retrySubject.next({ executionId, plan });
  }

  retryT1(executionId: string, plan: TradePlanResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.retryT1Subject.next({ executionId, plan });
  }

  retryLoad(): void {
    this.reloadSubject.next();
  }

  returnToCockpit(plan: TradePlanResponse): void {
    const origin = plan.originContext;
    if (!origin?.returnAvailable || !origin.opportunityId || !origin.marketId) return;
    void this.router.navigate(['/decision-workspace'], {
      queryParams: {
        accountId: origin.accountId,
        marketId: origin.marketId,
        opportunityId: origin.opportunityId,
        opportunityVersion: origin.opportunityVersion,
        sourceScanId: origin.sourceScanId,
      },
    });
  }

  retryCommand(view: Extract<PlanView, { status: 'error' }>): void {
    if (!view.plan || !view.retryAction) return;
    switch (view.retryAction) {
      case 'ACCEPT':
        this.accept(view.plan);
        break;
      case 'ACCEPT_AND_EVALUATE_RISK':
        this.acceptAndEvaluateRisk(view.plan);
        break;
      case 'REJECT':
        this.reject(view.plan);
        break;
      case 'RISK':
        this.evaluateRisk(view.plan);
        break;
      case 'EXECUTE':
        if (view.decision) this.execute(view.plan, view.decision);
        break;
      case 'AUTHORIZED_EXECUTE':
        if (view.execution) this.executeAuthorized(view.plan, view.execution);
        break;
      case 'RETRY':
        if (view.execution) this.retry(view.execution.id, view.plan);
        break;
      case 'RETRY_T1':
        if (view.execution) this.retryT1(view.execution.id, view.plan);
        break;
      case 'RECONCILE':
        if (view.execution) this.reconcile(view.execution.id, view.plan);
        break;
      case 'CHECK':
        this.check(view.plan, view.execution);
        break;
    }
  }

  reconcile(executionId: string, plan: TradePlanResponse): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.reconcileSubject.next({ executionId, plan });
  }

  check(plan: TradePlanResponse, execution?: ExecutionDto): void {
    if (this.commandInFlight) return;
    this.commandInFlight = true;
    this.checkSubject.next({ plan, execution });
  }

  errorTitle(view: Extract<PlanView, { status: 'error' }>): string {
    if (view.title) return view.title;
    switch (view.retryAction) {
      case 'ACCEPT':
      case 'ACCEPT_AND_EVALUATE_RISK':
      case 'REJECT':
        return 'Décision non confirmée';
      case 'RISK':
        return 'Risque non évalué';
      case 'EXECUTE':
      case 'AUTHORIZED_EXECUTE':
      case 'RETRY':
      case 'RETRY_T1':
        return ORDER_NOT_SENT;
      case 'RECONCILE':
        return 'Statut chez le broker non vérifié';
      case 'CHECK':
        return OUTCOME_UNKNOWN;
      default:
        return view.plan ? 'Ce plan ne peut pas être utilisé' : 'Plan non chargé';
    }
  }

  /** Live price of the plan's market. It only informs the trader: the service checks the market itself. */
  livePrice(plan: TradePlanResponse): Observable<LivePrice> {
    const known = this.livePrices.get(plan.id);
    if (known) return known;
    const price$ = (this.route.queryParamMap ?? of(null)).pipe(
      take(1),
      switchMap((query) => this.findMarket(plan, query?.get('marketId') ?? null)),
      switchMap((market) =>
        this.liveTicker(market).pipe(
          map((ticker): LivePrice => ({ market, ticker })),
          startWith<LivePrice>({ market, ticker: null }),
        ),
      ),
      catchError(() => of<LivePrice>({ ticker: 'UNAVAILABLE' })),
      shareReplay({ bufferSize: 1, refCount: true }),
    );
    this.livePrices.set(plan.id, price$);
    return price$;
  }

  private account(id: string): Observable<Account> {
    const known = this.accounts.get(id);
    if (known) return known;
    const account$ = this.accountService
      .getAccount(id)
      .pipe(shareReplay({ bufferSize: 1, refCount: false }));
    this.accounts.set(id, account$);
    return account$;
  }

  /**
   * cTrader takes the stop and the target of an order at market as distances. A simulated account keeps
   * the levels. False when the account cannot be read: the page then shows the plan's levels only.
   */
  keepsDistances(plan: TradePlanResponse): Observable<boolean> {
    const id = plan.tradingAccountId;
    const known = this.distanceKeepers.get(id);
    if (known) return known;
    const keeps$ = forkJoin([this.account(id), this.brokerAccountService.list()]).pipe(
      map(([account, brokers]) => {
        const broker = brokers.find((candidate) => candidate.id === account.brokerAccountId);
        return (
          broker?.executionMode === 'LIVE' &&
          broker.provider === CTRADER_PROVIDER_REGISTRATION_REFERENCE
        );
      }),
      catchError(() => of(false)),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.distanceKeepers.set(id, keeps$);
    return keeps$;
  }

  /** The identifier of the account stays when its name cannot be read. */
  accountName(plan: TradePlanResponse): Observable<string> {
    const id = plan.tradingAccountId;
    const known = this.accountNames.get(id);
    if (known) return known;
    const name$ = this.account(id).pipe(
      map((account) => account.name || id),
      catchError(() => of(id)),
      startWith(id),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    this.accountNames.set(id, name$);
    return name$;
  }

  /** Time between the plan prepared by the agent and the order. Null when it is not known. */
  timeToOrder(preparedAt: string | undefined, execution: ExecutionDto): string | null {
    // Refused just before the order: there is no order.
    if (execution.status === 'RISK_REVALIDATION_REJECTED') return null;
    const seconds = Math.round(
      (Date.parse(execution.createdAt) - Date.parse(preparedAt ?? '')) / 1000,
    );
    return seconds >= 0 ? durationText(seconds) : null;
  }

  statusLabel(status: ExecutionStatus, brokerOrderStatus: string | null = null): string {
    if (status === 'COMPLETED' && brokerOrderStatus === 'FILLED') return 'Filled by broker';
    return STATUS_LABELS[status] ?? status;
  }

  planForView(view: PlanView): TradePlanResponse | null {
    return 'plan' in view ? (view.plan ?? null) : null;
  }

  brokerOrderLabel(status: string | null): string {
    return status ? (BROKER_ORDER_LABELS[status] ?? status) : '';
  }

  /**
   * Runs a risk or execution step only once the account facts are recent enough for it. When they
   * cannot be refreshed, the step is not started and the user sees the reason.
   */
  private withRecentAccountFacts(
    plan: TradePlanResponse,
    step: () => Observable<PlanView>,
    retry: Pick<Extract<PlanView, { status: 'error' }>, 'retryAction' | 'decision' | 'execution'>,
  ): Observable<PlanView> {
    return this.accountService.refreshOldFacts(plan.tradingAccountId).pipe(
      map(() => null),
      catchError((error: unknown) =>
        of<PlanView>({
          status: 'error',
          message: accountRefreshErrorMessage(error),
          retryable: true,
          plan,
          ...retry,
        }),
      ),
      switchMap((failure) => (failure ? of(failure) : this.startStep(plan, step, retry))),
      startWith<PlanView>({ status: 'refreshingAccount' }),
    );
  }

  /** A step that cannot start sent nothing. The page says so and stays usable. */
  private startStep(
    plan: TradePlanResponse,
    step: () => Observable<PlanView>,
    retry: Pick<Extract<PlanView, { status: 'error' }>, 'retryAction' | 'decision' | 'execution'>,
  ): Observable<PlanView> {
    try {
      return step();
    } catch (error: unknown) {
      console.error(error);
      return of<PlanView>({
        status: 'error',
        message:
          'La page n’a pas pu préparer la demande : rien n’a été envoyé. Le plan garde son état actuel.',
        retryable: true,
        plan,
        ...retry,
      });
    }
  }

  private validationFailure(
    plan: TradePlanResponse,
    decision: RiskDecisionResponse,
    error: unknown,
  ): PlanView {
    const refusal = serviceRefusal(error);
    if (refusal?.nextStep === 'CHECK_OUTCOME') {
      return {
        status: 'error',
        title: 'Une exécution existe déjà',
        message: refusal.detail,
        retryable: false,
        plan,
        retryAction: 'CHECK',
      };
    }
    return {
      status: 'error',
      title: ORDER_NOT_SENT,
      message: errorMessage(error, 'L’exécution n’a pas pu être préparée.'),
      retryable: true,
      plan,
      // Another attempt only helps when the service did not answer.
      ...(mayHaveBeenSent(error) ? { retryAction: 'EXECUTE' as const, decision } : {}),
    };
  }

  /** The request that sends the order failed. Without a clear refusal, the order may exist. */
  private submissionFailure(
    plan: TradePlanResponse,
    execution: ExecutionDto,
    error: unknown,
  ): PlanView {
    if (mayHaveBeenSent(error)) {
      return {
        status: 'error',
        message:
          serviceRefusal(error)?.detail ??
          'Trading OS n’a pas reçu de réponse claire. L’ordre est peut-être chez le broker. Vérifiez le résultat avant toute autre action.',
        retryable: false,
        plan,
        retryAction: 'CHECK',
        execution,
      };
    }
    return {
      status: 'error',
      title: ORDER_NOT_SENT,
      message: errorMessage(error, 'L’ordre a été refusé avant son envoi.'),
      retryable: true,
      plan,
      ...(serviceRefusal(error)?.nextStep === 'RETRY_LATER'
        ? { retryAction: 'AUTHORIZED_EXECUTE' as const, execution }
        : {}),
    };
  }

  /** Reads the recorded execution. It never sends an order. */
  private checkOutcome(
    plan: TradePlanResponse,
    execution: ExecutionDto | undefined,
  ): Observable<PlanView> {
    const unknown = (message: string): PlanView => ({
      status: 'error',
      message,
      retryable: false,
      plan,
      retryAction: 'CHECK',
      execution,
    });
    const recorded$: Observable<RecordedExecution | null> = execution
      ? this.executionService
          .getExecution(execution.id)
          .pipe(map((current) => ({ plan, execution: current })))
      : this.findExecution(plan);
    return recorded$.pipe(
      switchMap((recorded) => {
        if (!recorded) {
          return of(
            unknown(
              'Aucune exécution n’a été trouvée pour ce plan. Vérifiez vos ordres et positions chez le broker.',
            ),
          );
        }
        return this.isNotSubmitted(recorded.execution)
          ? of(
              unknown(
                'Trading OS n’a pas encore enregistré d’envoi. L’ordre peut être en cours d’envoi ou déjà chez le broker. Vérifiez vos ordres et positions chez le broker.',
              ),
            )
          : this.pollOrResult(recorded.plan, recorded.execution);
      }),
      catchError(() =>
        of(
          unknown(
            'Le résultat n’a pas pu être lu. Réessayez, ou vérifiez vos ordres et positions chez le broker.',
          ),
        ),
      ),
    );
  }

  /**
   * Finds the latest execution of this plan. A plan gets a new version at each step, so its
   * execution can carry a later version than the page, but never an earlier one.
   */
  private findExecution(plan: TradePlanResponse): Observable<RecordedExecution | null> {
    return this.executionService.list().pipe(
      switchMap((executions) => {
        const [latest] = executions
          .filter(
            (item) =>
              item.tradePlanId === plan.id &&
              item.tradePlanVersion !== null &&
              item.tradePlanVersion >= plan.version,
          )
          .sort((a, b) => b.tradePlanVersion! - a.tradePlanVersion!);
        if (!latest) return of(null);
        return forkJoin({
          // The page then describes the exact version that was sent.
          plan:
            latest.tradePlanVersion === plan.version
              ? of(plan)
              : this.tradePlanService.getPlan(plan.id, latest.tradePlanVersion!),
          execution: this.executionService.getExecution(latest.id),
        });
      }),
    );
  }

  private isNotSubmitted(execution: ExecutionDto): boolean {
    return execution.status === 'CREATED' || execution.status === 'VALIDATED';
  }

  private pollOrResult(plan: TradePlanResponse, execution: ExecutionDto): Observable<PlanView> {
    if (
      !shouldPoll(execution.status) ||
      execution.status === 'SUBMISSION_OUTCOME_UNKNOWN' ||
      execution.status === 'RECOVERY_BLOCKED'
    ) {
      return of<PlanView>({ status: 'executionResult', plan, execution });
    }
    const startTime = Date.now();
    const maxDuration = 5 * 60 * 1000;
    return of(execution).pipe(
      expand((current) => {
        if (
          this.destroyed ||
          isTerminal(current.status) ||
          current.status === 'FAILED' ||
          current.status === 'SUBMISSION_OUTCOME_UNKNOWN' ||
          current.status === 'RECOVERY_BLOCKED' ||
          Date.now() - startTime >= maxDuration
        ) {
          return EMPTY;
        }
        const delay = Date.now() - startTime > 30_000 ? 5000 : 2000;
        return timer(delay).pipe(
          switchMap(() =>
            this.executionService.getExecution(execution.id).pipe(catchError(() => of(current))),
          ),
        );
      }),
      takeWhile(
        (exec) =>
          !this.destroyed &&
          !isTerminal(exec.status) &&
          exec.status !== 'FAILED' &&
          exec.status !== 'SUBMISSION_OUTCOME_UNKNOWN' &&
          exec.status !== 'RECOVERY_BLOCKED' &&
          Date.now() - startTime < maxDuration,
        true,
      ),
      map((exec) => {
        const timedOut =
          Date.now() - startTime >= maxDuration &&
          shouldPoll(exec.status) &&
          exec.status !== 'SUBMISSION_OUTCOME_UNKNOWN' &&
          exec.status !== 'RECOVERY_BLOCKED';
        return shouldPoll(exec.status) &&
          !isTerminal(exec.status) &&
          exec.status !== 'FAILED' &&
          !timedOut
          ? { status: 'executionPolling' as const, plan, execution: exec }
          : {
              status: 'executionResult' as const,
              plan,
              execution: timedOut
                ? {
                    ...exec,
                    status: 'RECOVERY_BLOCKED' as const,
                    failureReason:
                      'Le résultat chez le broker n’a pas pu être confirmé dans le délai prévu.',
                  }
                : exec,
            };
      }),
    );
  }

  /** A recorded execution may exist: the page must not look like nothing was sent. */
  private executionUnreadable(plan: TradePlanResponse, error: unknown): PlanView {
    return {
      status: 'error',
      title: 'État de l’ordre non lu',
      message: `${errorMessage(
        error,
        'L’exécution de ce plan n’a pas pu être lue.',
      )} Un ordre existe peut-être déjà pour ce plan.`,
      retryable: true,
      plan,
    };
  }

  private toViewForPlan(plan: TradePlanResponse): PlanView {
    switch (plan.status) {
      case 'PROPOSED':
        return { status: 'proposal', plan };
      case 'ACCEPTED':
        return { status: 'accepted', plan };
      case 'REJECTED':
        return { status: 'rejected', plan };
      case 'DRAFT':
        return { status: 'proposal', plan };
      case 'RISK_VALIDATED':
        return { status: 'riskValidated', plan };
      case 'READY_TO_EXECUTE':
        return { status: 'readyToExecute', plan };
      case 'EXECUTED':
        return { status: 'executed', plan };
      case 'EXPIRED':
        return { status: 'expired', plan };
      default:
        return {
          status: 'error',
          message: 'L’état de ce plan n’est pas reconnu.',
          retryable: false,
          plan,
        };
    }
  }

  private loadPlanView(
    plan: TradePlanResponse,
    marketId: string | null = null,
  ): Observable<PlanView> {
    // These versions are final: no order can follow them.
    if (plan.status === 'REJECTED' || plan.status === 'EXPIRED') {
      return of(this.toViewForPlan(plan));
    }
    return this.findExecution(plan).pipe(
      map((recorded) => ({ recorded })),
      catchError((error: unknown) => of({ failure: this.executionUnreadable(plan, error) })),
      switchMap((search): Observable<PlanView> => {
        if ('failure' in search) return of(search.failure);
        if (!search.recorded) return this.loadPlanWithoutExecution(plan, marketId);
        return this.isNotSubmitted(search.recorded.execution)
          ? of<PlanView>({ status: 'authorizedExecution', ...search.recorded })
          : this.pollOrResult(search.recorded.plan, search.recorded.execution);
      }),
    );
  }

  /** Accepting creates a new version: a reload must open that one, not the decided proposal. */
  private keepAcceptedVersionInAddress(plan: TradePlanResponse): void {
    void this.router.navigate(['/trade-planning/plans', plan.id, 'versions', plan.version], {
      replaceUrl: true,
      queryParamsHandling: 'preserve',
    });
  }

  private loadPlanWithoutExecution(
    plan: TradePlanResponse,
    marketId: string | null,
  ): Observable<PlanView> {
    if (plan.status === 'PROPOSED' || plan.status === 'DRAFT') {
      return this.loadProposalView(plan, marketId);
    }
    if (plan.status === 'ACCEPTED') {
      // A plan version keeps its approval. The current risk is checked again when the order is sent.
      return this.tradePlanService.getLatestRiskEvaluation(plan.id, plan.version).pipe(
        map((storedRisk): PlanView =>
          storedRisk?.approved
            ? { status: 'executionReady', plan, decision: storedRisk }
            : { status: 'accepted', plan, storedRisk },
        ),
        catchError(() => of<PlanView>({ status: 'accepted', plan, storedRiskUnavailable: true })),
      );
    }
    return of(this.toViewForPlan(plan));
  }

  private loadProposalView(plan: TradePlanResponse, marketId: string | null): Observable<PlanView> {
    const projection$ =
      typeof this.tradePlanService.getProjection === 'function'
        ? this.tradePlanService.getProjection(plan.id, plan.version).pipe(
            map((projection) => ({ projection, projectionFailure: false })),
            catchError(() => of({ projection: null, projectionFailure: true })),
          )
        : of({ projection: null, projectionFailure: false });
    const market$ = this.findMarket(plan, marketId);
    return forkJoin({ market: market$, projection: projection$ }).pipe(
      switchMap(({ market, projection: projectionState }) =>
        this.marketService.findOhlcHistory(market.marketId, OhlcInterval.ONE_HOUR, 24).pipe(
          map((candles) => ({
            status: 'proposal' as const,
            plan,
            projection: projectionState.projection,
            projectionFailure: projectionState.projectionFailure,
            market,
            candles,
          })),
        ),
      ),
    );
  }

  private findMarket(plan: TradePlanResponse, marketId: string | null): Observable<MarketResponse> {
    return this.marketService.findAll().pipe(
      map((markets) => {
        const selectedMarketId = marketId ?? plan.originContext?.marketId ?? null;
        const market = selectedMarketId
          ? markets.find((candidate) => candidate.marketId === selectedMarketId)
          : markets.find((candidate) => this.isPlanMarket(candidate, plan));
        if (!market) throw new Error(`Market data is unavailable for ${plan.instrument}.`);
        return market;
      }),
    );
  }

  private liveTicker(market: MarketResponse): Observable<TickerEvent | 'INTERRUPTED'> {
    return keepLive(
      () =>
        this.marketService
          .subscribe(market.marketId, this.tickerRequest)
          .pipe(
            switchMap(() =>
              this.marketDataStreamService.streamTicker(market.symbol, market.marketId),
            ),
          ),
      'INTERRUPTED' as const,
    );
  }

  /** Several providers and product types share a symbol, so the plan's exact market must match. */
  private isPlanMarket(market: MarketResponse, plan: TradePlanResponse): boolean {
    return (
      market.symbol.toUpperCase() === plan.instrument.toUpperCase() &&
      (!plan.instrumentProvider ||
        market.provider.toUpperCase() === plan.instrumentProvider.toUpperCase()) &&
      (!plan.instrumentProductType || market.productType === plan.instrumentProductType)
    );
  }
}
