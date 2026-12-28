import { AsyncPipe, CurrencyPipe, DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  distinctUntilChanged,
  finalize,
  map,
  merge,
  Observable,
  of,
  shareReplay,
  startWith,
  Subject,
  switchMap,
  timer,
} from 'rxjs';
import { v4 as uuidv4 } from 'uuid';
import { Account } from '../../../../core/models/account.model';
import {
  ClosedTradeView,
  OpenPositionDashboardView,
  PositionProtectionStatus,
  PositionSource,
} from '../../../../core/models/dashboard-summary.model';
import {
  PositionCloseStatus,
  ReconciliationResult,
  PositionCloseResponse,
} from '../../../../core/models/position-close.model';
import { AccountService } from '../../../../core/services/account.service';
import { PositionService } from '../../../../core/services/position.service';
import {
  mayHaveBeenSent,
  refusalMessage,
  serviceRefusal,
} from '../../../../core/utils/service-refusal';

const CLOSE_OUTCOME_UNKNOWN =
  'Trading OS n’a pas reçu de réponse claire. La position est peut-être fermée. Vérifiez-la avant de recommencer.';

interface AccountsState {
  accounts: Account[];
  loading: boolean;
  error: boolean;
}

interface ClosedTradesState {
  trades: ClosedTradeView[];
  loading: boolean;
  error: boolean;
}

/** No position was open at the last synchronization, which is too old to say so for now. */
interface LastEmptySnapshot {
  observedAt: string;
  /** Why the information is late, when a newer synchronization should already exist. */
  lateReason: string | null;
}

interface PositionCloseState {
  accountId: string | null;
  positionId: string;
  symbol: string | null;
  source: PositionSource | null;
  status: PositionCloseStatus | null;
  externalOrderId: string | null;
  failureReason: string | null;
  resolvedMutationScope: string | null;
  reconciliationResult: ReconciliationResult | null;
  commandId: string | null;
  showConfirmation: boolean;
  inFlight: boolean;
}

interface PositionsViewModel {
  accountsState: AccountsState;
  selectedAccountId: string | null;
  accountSelectionError: string | null;
  positions: OpenPositionDashboardView[];
  positionsLoading: boolean;
  positionsError: string | null;
  lastEmpty: LastEmptySnapshot | null;
  closeStates: Map<string, PositionCloseState>;
  closeResults: PositionCloseState[];
}

@Component({
  selector: 'app-positions',
  imports: [AsyncPipe, CurrencyPipe, DatePipe, DecimalPipe, RouterLink],
  templateUrl: './positions.html',
  styleUrl: './positions.scss',
})
export class Positions {
  private readonly route = inject(ActivatedRoute);
  private readonly accountService = inject(AccountService);
  private readonly positionService = inject(PositionService);
  private readonly selectedAccountId = new BehaviorSubject<string | null>(
    this.route.snapshot.queryParamMap.get('accountId'),
  );
  private readonly refreshPositions = new Subject<void>();
  private readonly lastPositionsByAccount = new Map<string, OpenPositionDashboardView[]>();
  private readonly closeStates = new Map<string, PositionCloseState>();

  private readonly accountsState$: Observable<AccountsState> = this.accountService
    .getAccounts()
    .pipe(
      map((accounts) => ({ accounts, loading: false, error: false })),
      catchError(() => of({ accounts: [], loading: false, error: true })),
      startWith({ accounts: [], loading: true, error: false }),
      shareReplay({ bufferSize: 1, refCount: true }),
    );

  readonly viewModel$: Observable<PositionsViewModel> = combineLatest([
    this.accountsState$,
    this.selectedAccountId,
  ]).pipe(
    map(([accountsState, selectedAccountId]) => {
      const accounts = accountsState.accounts;
      const requestedAccountIsInvalid =
        selectedAccountId !== null && !accounts.some((a) => a.accountId === selectedAccountId);
      const effectiveId =
        selectedAccountId && !requestedAccountIsInvalid
          ? selectedAccountId
          : selectedAccountId === null
            ? (accounts[0]?.accountId ?? null)
            : null;
      return {
        accountsState,
        selectedAccountId: effectiveId,
        accountSelectionError: requestedAccountIsInvalid
          ? 'Le compte demandé n’est pas disponible pour cet utilisateur.'
          : null,
      };
    }),
    switchMap(({ accountsState, selectedAccountId, accountSelectionError }) => {
      if (!selectedAccountId) {
        return of({
          accountsState,
          selectedAccountId,
          accountSelectionError,
          positions: [] as OpenPositionDashboardView[],
          positionsLoading: false,
          positionsError: null,
          lastEmpty: null,
          closeStates: new Map(),
          closeResults: this.closeResultStates(selectedAccountId),
        });
      }

      return merge(timer(0, 10_000), this.refreshPositions).pipe(
        switchMap(() =>
          this.positionService.getPositions(selectedAccountId).pipe(
            map((positions) => {
              this.lastPositionsByAccount.set(selectedAccountId, positions);
              return {
                accountsState,
                selectedAccountId,
                accountSelectionError,
                positions,
                positionsLoading: false,
                positionsError: null,
                lastEmpty: null,
                closeStates: this.closeStates,
                closeResults: this.closeResultStates(selectedAccountId),
              };
            }),
            catchError((error: unknown) => {
              const lastEmpty = this.lastEmptySnapshot(error);
              if (lastEmpty) this.lastPositionsByAccount.delete(selectedAccountId);
              return of({
                accountsState,
                selectedAccountId,
                accountSelectionError,
                positions: this.lastPositionsByAccount.get(selectedAccountId) ?? [],
                positionsLoading: false,
                positionsError: lastEmpty ? null : this.positionsErrorMessage(error),
                lastEmpty,
                closeStates: this.closeStates,
                closeResults: this.closeResultStates(selectedAccountId),
              });
            }),
          ),
        ),
        startWith({
          accountsState,
          selectedAccountId,
          accountSelectionError,
          positions: [] as OpenPositionDashboardView[],
          positionsLoading: true,
          positionsError: null,
          lastEmpty: null,
          closeStates: new Map(),
          closeResults: this.closeResultStates(selectedAccountId),
        }),
      );
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly closedTrades$: Observable<ClosedTradesState | null> = this.viewModel$.pipe(
    map((viewModel) => viewModel.selectedAccountId),
    distinctUntilChanged(),
    switchMap((accountId) =>
      accountId === null
        ? of(null)
        : merge(timer(0, 60_000), this.refreshPositions).pipe(
            switchMap(() =>
              this.positionService.getClosedTrades(accountId).pipe(
                map((trades) => ({ trades, loading: false, error: false })),
                catchError(() => of({ trades: [], loading: false, error: true })),
              ),
            ),
            startWith({ trades: [], loading: true, error: false }),
          ),
    ),
  );

  selectAccount(accountId: string): void {
    this.selectedAccountId.next(accountId);
  }

  getCloseState(
    positionId: string,
    accountId: string | null = this.selectedAccountId.value,
  ): PositionCloseState {
    const key = this.closeStateKey(accountId, positionId);
    let state = this.closeStates.get(key);
    if (!state) {
      state = {
        accountId,
        positionId,
        symbol: null,
        source: null,
        status: null,
        externalOrderId: null,
        failureReason: null,
        resolvedMutationScope: null,
        reconciliationResult: null,
        commandId: null,
        showConfirmation: false,
        inFlight: false,
      };
      this.closeStates.set(key, state);
    }
    return state;
  }

  showCloseConfirmation(position: OpenPositionDashboardView): void {
    const state = this.getCloseState(position.positionId, position.accountId);
    state.symbol = position.symbol;
    state.source = position.source;
    state.showConfirmation = true;
  }

  cancelCloseConfirmation(
    positionId: string,
    accountId: string | null = this.selectedAccountId.value,
  ): void {
    const state = this.getCloseState(positionId, accountId);
    state.showConfirmation = false;
  }

  confirmFullExposureClose(accountId: string, position: OpenPositionDashboardView): void {
    const state = this.getCloseState(position.positionId, accountId);
    if (state.inFlight) return;
    state.symbol = position.symbol;
    state.source = position.source;
    state.inFlight = true;
    const idempotencyKey = uuidv4();

    const closeRequest =
      position.source === 'TRADING_CORE'
        ? this.positionService.closePaperPosition(accountId, position.positionId, idempotencyKey)
        : this.positionService.closePosition(accountId, position.positionId, idempotencyKey);
    closeRequest.pipe(finalize(() => (state.inFlight = false))).subscribe({
      next: (response) => {
        state.commandId = response.commandId;
        state.status = response.status as PositionCloseStatus;
        state.externalOrderId = response.externalOrderId;
        state.failureReason = this.closeReason(response.status, response);
        state.resolvedMutationScope = response.resolvedMutationScope;
        state.reconciliationResult = response.reconciliationResult;
        state.showConfirmation = false;
        this.refreshPositions.next();
      },
      error: (error: unknown) => {
        const unknown = mayHaveBeenSent(error);
        state.status = unknown ? 'UNKNOWN' : 'REJECTED';
        state.commandId = null;
        state.failureReason =
          serviceRefusal(error)?.detail ??
          (unknown ? CLOSE_OUTCOME_UNKNOWN : 'La demande de fermeture a été refusée.');
        state.showConfirmation = false;
        this.refreshPositions.next();
      },
    });
  }

  reconcile(accountId: string, positionId: string): void {
    const state = this.getCloseState(positionId, accountId);
    if (!state.commandId) return;

    const resolvedAccountId = state.accountId ?? accountId;
    this.positionService.reconcileClose(resolvedAccountId, state.commandId).subscribe({
      next: (response) => {
        state.commandId = response.commandId;
        state.status = response.status as PositionCloseStatus;
        state.externalOrderId = response.externalOrderId;
        state.failureReason = this.closeReason(response.status, response);
        state.resolvedMutationScope = response.resolvedMutationScope;
        state.reconciliationResult = response.reconciliationResult;
        this.refreshPositions.next();
      },
      error: (error: unknown) => {
        state.failureReason = `${refusalMessage(
          error,
          'La vérification n’a pas abouti.',
        )} Le résultat reste inconnu : vérifiez la position chez le broker.`;
      },
    });
  }

  /** The request got no clear answer and left no command to reconcile: the trader checks. */
  needsManualCheck(state: PositionCloseState): boolean {
    return state.status === 'UNKNOWN' && state.commandId === null;
  }

  confirmStillOpen(state: PositionCloseState): void {
    state.status = null;
    state.failureReason = null;
    this.refreshPositions.next();
  }

  /** The recorded reason of an unknown outcome is technical and does not say what to do. */
  private closeReason(status: string, response: PositionCloseResponse): string | null {
    return status === 'UNKNOWN'
      ? CLOSE_OUTCOME_UNKNOWN
      : (response.failureDetail ?? response.failureReason);
  }

  private positionsErrorMessage(error: unknown): string {
    return (
      serviceRefusal(error)?.detail ??
      'Les données des positions sont temporairement indisponibles.'
    );
  }

  private lastEmptySnapshot(error: unknown): LastEmptySnapshot | null {
    const refusal = serviceRefusal(error);
    const body = error instanceof HttpErrorResponse ? error.error : null;
    if (refusal?.code !== 'POSITION_SNAPSHOT_TOO_OLD' || Number.isNaN(Date.parse(body.observedAt)))
      return null;
    return { observedAt: body.observedAt, lateReason: body.late ? refusal.detail : null };
  }

  /** The time alone is only clear for today. */
  observedFormat(observedAt: string): string {
    return new Date(observedAt).toDateString() === new Date().toDateString()
      ? 'HH:mm'
      : "HH:mm 'le' dd/MM/yyyy";
  }

  /** cTrader positions come from the last synchronization and are closed in cTrader. */
  contractIssueLabel(issue: string): string {
    switch (issue) {
      case 'MARKET_UNKNOWN':
        return 'ce marché est absent du catalogue de Trading OS';
      case 'MARKET_AMBIGUOUS':
        return 'plusieurs marchés du catalogue correspondent';
      case 'MARKET_DATA_UNAVAILABLE':
        return 'le catalogue des marchés était indisponible pendant la synchronisation';
      default:
        return 'les caractéristiques du contrat sont incomplètes';
    }
  }

  isCTrader(position: OpenPositionDashboardView): boolean {
    return position.provider === 'CTRADER';
  }

  pnlClass(value: number | null): string {
    if (value === null || value === 0) {
      return '';
    }
    return value > 0 ? 'positive' : 'negative';
  }

  protectionStatusLabel(status: PositionProtectionStatus): string {
    switch (status) {
      case 'PROTECTED':
        return 'Protégé';
      case 'MISSING_STOP_LOSS':
        return 'Stop loss manquant';
      case 'UNKNOWN':
        return 'Inconnu';
    }
  }

  protectionStatusClass(status: PositionProtectionStatus): string {
    switch (status) {
      case 'PROTECTED':
        return 'protected';
      case 'MISSING_STOP_LOSS':
        return 'missing-sl';
      case 'UNKNOWN':
        return 'unknown';
    }
  }

  closeStatusLabel(status: PositionCloseStatus | null): string {
    if (!status) return '';
    switch (status) {
      case 'CREATED':
        return 'Créée';
      case 'SUBMITTED':
        return 'Soumise';
      case 'ACKNOWLEDGED':
        return 'Reconnue';
      case 'REJECTED':
        return 'Rejetée';
      case 'UNKNOWN':
        return 'Incertain';
      case 'CLOSED':
        return 'Fermée';
      case 'NOT_SUBMITTED':
        return 'Non soumise';
    }
  }

  closeStatusClass(status: PositionCloseStatus | null): string {
    if (!status) return '';
    switch (status) {
      case 'CREATED':
      case 'SUBMITTED':
        return 'pending';
      case 'ACKNOWLEDGED':
        return 'acknowledged';
      case 'REJECTED':
        return 'rejected';
      case 'UNKNOWN':
        return 'unknown';
      case 'CLOSED':
        return 'closed';
      case 'NOT_SUBMITTED':
        return 'not-submitted';
    }
  }

  isActiveStatus(status: PositionCloseStatus | null): boolean {
    return (
      status === 'CREATED' ||
      status === 'SUBMITTED' ||
      status === 'ACKNOWLEDGED' ||
      status === 'UNKNOWN'
    );
  }

  isReconcilable(status: PositionCloseStatus | null): boolean {
    return status === 'ACKNOWLEDGED' || status === 'UNKNOWN';
  }

  reconciliationLabel(result: ReconciliationResult | null): string {
    if (!result) return '';
    switch (result) {
      case 'EXPOSURE_CONFIRMED_ABSENT':
        return 'Exposition confirmée absente';
      case 'COMMAND_CONFIRMED_NOT_EXECUTED':
        return 'Commande non exécutée';
      case 'RECONCILIATION_INCONCLUSIVE':
        return 'Réconciliation inconclusive';
    }
  }

  private closeResultStates(accountId: string | null): PositionCloseState[] {
    return Array.from(this.closeStates.values()).filter(
      (state) => state.accountId === accountId && state.status !== null,
    );
  }

  private closeStateKey(accountId: string | null, positionId: string): string {
    return `${accountId ?? 'unknown'}:${positionId}`;
  }
}
