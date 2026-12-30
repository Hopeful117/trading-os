import { AsyncPipe, CurrencyPipe, DatePipe, DecimalPipe, NgTemplateOutlet } from '@angular/common';
import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  concat,
  defer,
  map,
  Observable,
  of,
  repeat,
  shareReplay,
  startWith,
  Subject,
  switchMap,
  takeWhile,
  tap,
} from 'rxjs';
import { Account } from '../../../../core/models/account.model';
import {
  ChallengeDefinition,
  ChallengeInstance,
  ChallengeProgress,
  ChallengeStatus,
  challengeErrorCode,
} from '../../../../core/models/challenge.model';
import { AccountService } from '../../../../core/services/account.service';
import { ChallengeService } from '../../../../core/services/challenge.service';
import { errorMessage } from '../../../../core/utils/service-refusal';

const PROGRESS_POLL_INTERVAL_MS = 5_000;

interface AccountsState {
  accounts: Account[];
  loading: boolean;
  error: boolean;
}

interface CatalogState {
  definitions: ChallengeDefinition[];
  loading: boolean;
  error: boolean;
}

type ProgressState =
  | { kind: 'idle' | 'loading' | 'none'; message?: string }
  | { kind: 'available'; progress: ChallengeProgress }
  | { kind: 'error'; message: string };

type StartState =
  | { kind: 'idle'; accountId: string | null }
  | { kind: 'starting'; accountId: string }
  | { kind: 'success'; accountId: string; instance: ChallengeInstance }
  | { kind: 'error'; accountId: string; message: string };

type EndState =
  | { kind: 'idle' | 'ending'; accountId: string | null }
  | { kind: 'error'; accountId: string; message: string };

const PRODUCT_LABELS: Record<string, string> = {
  FREE_TRIAL_2_STEP: 'Essai gratuit 2-Step',
  '2_STEP': '2-Step',
};

interface ChallengeViewModel {
  accountsState: AccountsState;
  selectedAccountId: string | null;
  catalog: CatalogState;
  selectedDefinition: ChallengeDefinition | null;
  selectedDefinitionKey: string | null;
  progress: ProgressState;
  start: StartState;
  startDefinition: ChallengeDefinition | null;
  startDefinitionKey: string | null;
  startDate: string;
  end: EndState;
  endReason: string;
}

interface StartRequest {
  accountId: string;
  definition: ChallengeDefinition;
  evaluationStartedOn: string;
}

interface EndRequest {
  accountId: string;
  reason: string;
}

@Component({
  selector: 'app-challenge-dashboard',
  imports: [AsyncPipe, CurrencyPipe, DatePipe, DecimalPipe, NgTemplateOutlet, RouterLink],
  templateUrl: './challenge-dashboard.html',
  styleUrl: './challenge-dashboard.scss',
})
export class ChallengeDashboard {
  private readonly accountService = inject(AccountService);
  private readonly challengeService = inject(ChallengeService);
  private readonly selectedAccountId = new BehaviorSubject<string | null>(null);
  private readonly selectedDefinitionKey = new BehaviorSubject<string | null>(null);
  private readonly startDate = new BehaviorSubject('');
  private readonly endReason = new BehaviorSubject('');
  private readonly startRequests = new Subject<StartRequest>();
  private readonly endRequests = new Subject<EndRequest>();
  private readonly progressRefresh = new Subject<void>();
  private accountsSnapshot: Account[] = [];
  private catalogSnapshot: ChallengeDefinition[] = [];

  private readonly accountsState$: Observable<AccountsState> = this.accountService
    .getAccounts()
    .pipe(
      tap((accounts) => {
        this.accountsSnapshot = accounts;
        if (!accounts.some((account) => account.accountId === this.selectedAccountId.value)) {
          this.selectedAccountId.next(accounts[0]?.accountId ?? null);
        }
      }),
      map((accounts) => ({ accounts, loading: false, error: false })),
      catchError(() => of({ accounts: [], loading: false, error: true })),
      startWith({ accounts: [], loading: true, error: false }),
      shareReplay({ bufferSize: 1, refCount: true }),
    );

  private readonly catalogState$: Observable<CatalogState> = this.challengeService
    .findCatalog()
    .pipe(
      tap((definitions) => {
        this.catalogSnapshot = definitions;
        if (
          !definitions.some(
            (definition) => this.definitionKey(definition) === this.selectedDefinitionKey.value,
          )
        ) {
          this.selectedDefinitionKey.next(
            definitions[0] ? this.definitionKey(definitions[0]) : null,
          );
        }
      }),
      map((definitions) => ({ definitions, loading: false, error: false })),
      catchError(() => of({ definitions: [], loading: false, error: true })),
      startWith({ definitions: [], loading: true, error: false }),
      shareReplay({ bufferSize: 1, refCount: true }),
    );

  private readonly effectiveAccountId$ = combineLatest([
    this.accountsState$,
    this.selectedAccountId,
  ]).pipe(
    map(([state, selectedId]) =>
      selectedId && state.accounts.some((account) => account.accountId === selectedId)
        ? selectedId
        : (state.accounts[0]?.accountId ?? null),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  private readonly progressState$: Observable<ProgressState> = combineLatest([
    this.effectiveAccountId$,
    this.progressRefresh.pipe(startWith(undefined)),
  ]).pipe(
    switchMap(([accountId]) => {
      if (!accountId) {
        return of<ProgressState>({ kind: 'idle' });
      }

      return defer(() => this.challengeService.findProgress(accountId)).pipe(
        map((progress) => ({ kind: 'available', progress }) as ProgressState),
        catchError((error: unknown) =>
          of<ProgressState>(
            challengeErrorCode(error) === 'CHALLENGE_NOT_STARTED'
              ? { kind: 'none' }
              : {
                  kind: 'error',
                  message: errorMessage(
                    error,
                    'La progression Challenge est temporairement indisponible.',
                  ),
                },
          ),
        ),
        // The next request waits for this answer, so a slow one never piles up others.
        repeat({ delay: PROGRESS_POLL_INTERVAL_MS }),
        startWith<ProgressState>({ kind: 'loading' }),
        takeWhile(
          (state) =>
            state.kind === 'loading' ||
            (state.kind === 'available' && state.progress.status === 'ACTIVE'),
          true,
        ),
      );
    }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  private readonly startState$: Observable<StartState> = this.startRequests.pipe(
    switchMap(({ accountId, definition, evaluationStartedOn }) =>
      concat(
        of<StartState>({ kind: 'starting', accountId }),
        this.challengeService
          .startChallenge(accountId, {
            definitionId: definition.id,
            definitionVersion: definition.definitionVersion,
            ...(evaluationStartedOn ? { evaluationStartedOn } : {}),
          })
          .pipe(
            tap(() => this.progressRefresh.next()),
            map((instance) => ({ kind: 'success', accountId, instance }) as StartState),
            catchError((error: unknown) =>
              of<StartState>({
                kind: 'error',
                accountId,
                message: errorMessage(error, 'Le Challenge n’a pas pu démarrer.'),
              }),
            ),
          ),
      ),
    ),
    startWith<StartState>({ kind: 'idle', accountId: null }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  private readonly endState$: Observable<EndState> = this.endRequests.pipe(
    switchMap(({ accountId, reason }) =>
      concat(
        of<EndState>({ kind: 'ending', accountId }),
        this.challengeService.endChallenge(accountId, reason).pipe(
          tap(() => {
            this.endReason.next('');
            this.progressRefresh.next();
          }),
          map(() => ({ kind: 'idle', accountId }) as EndState),
          catchError((error: unknown) =>
            of<EndState>({
              kind: 'error',
              accountId,
              message: errorMessage(error, 'Le suivi n’a pas pu être arrêté.'),
            }),
          ),
        ),
      ),
    ),
    startWith<EndState>({ kind: 'idle', accountId: null }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly viewModel$: Observable<ChallengeViewModel> = combineLatest({
    accountsState: this.accountsState$,
    selectedAccountId: this.effectiveAccountId$,
    catalog: this.catalogState$,
    selectedDefinitionKey: this.selectedDefinitionKey,
    progress: this.progressState$,
    start: this.startState$,
    startDate: this.startDate,
    end: this.endState$,
    endReason: this.endReason,
  }).pipe(
    map(
      ({
        accountsState,
        selectedAccountId,
        catalog,
        selectedDefinitionKey,
        progress,
        start,
        startDate,
        end,
        endReason,
      }) => ({
        accountsState,
        selectedAccountId,
        catalog,
        selectedDefinition: (() => {
          const activeDefinitionKey =
            progress.kind === 'available'
              ? this.definitionKeyFromParts(
                  progress.progress.definitionId,
                  progress.progress.definitionVersion,
                )
              : null;
          const effectiveDefinitionKey = activeDefinitionKey ?? selectedDefinitionKey;
          return (
            catalog.definitions.find(
              (definition) => this.definitionKey(definition) === effectiveDefinitionKey,
            ) ??
            catalog.definitions[0] ??
            null
          );
        })(),
        selectedDefinitionKey:
          progress.kind === 'available'
            ? this.definitionKeyFromParts(
                progress.progress.definitionId,
                progress.progress.definitionVersion,
              )
            : selectedDefinitionKey,
        progress,
        start:
          start.accountId === selectedAccountId || start.kind === 'idle'
            ? start
            : ({ kind: 'idle', accountId: selectedAccountId } as StartState),
        startDefinition:
          catalog.definitions.find(
            (definition) => this.definitionKey(definition) === selectedDefinitionKey,
          ) ?? null,
        startDefinitionKey: selectedDefinitionKey,
        startDate,
        end:
          end.accountId === selectedAccountId
            ? end
            : ({ kind: 'idle', accountId: selectedAccountId } as EndState),
        endReason,
      }),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  selectAccount(accountId: string): void {
    this.selectedAccountId.next(accountId);
  }

  selectDefinition(definition: ChallengeDefinition): void {
    this.selectedDefinitionKey.next(this.definitionKey(definition));
  }

  startSelectedChallenge(): void {
    const accountId = this.selectedAccountId.value ?? this.accountsSnapshot[0]?.accountId;
    const definition =
      this.catalogSnapshot.find(
        (candidate) => this.definitionKey(candidate) === this.selectedDefinitionKey.value,
      ) ?? this.catalogSnapshot[0];
    const evaluationStartedOn = definition?.evaluationStartRequired ? this.startDate.value : '';
    if (!accountId || !definition || (definition.evaluationStartRequired && !evaluationStartedOn)) {
      return;
    }
    this.startRequests.next({ accountId, definition, evaluationStartedOn });
  }

  setStartDate(day: string): void {
    this.startDate.next(day);
  }

  setEndReason(reason: string): void {
    this.endReason.next(reason);
  }

  endChallenge(accountId: string): void {
    const reason = this.endReason.value.trim();
    if (reason) {
      this.endRequests.next({ accountId, reason });
    }
  }

  productLabel(product: string): string {
    return PRODUCT_LABELS[product] ?? product;
  }

  definitionKey(definition: ChallengeDefinition): string {
    return this.definitionKeyFromParts(definition.id, definition.definitionVersion);
  }

  private definitionKeyFromParts(id: string, definitionVersion: string): string {
    return `${id}::${definitionVersion}`;
  }

  statusClass(status: ChallengeStatus): string {
    return status.toLowerCase();
  }

  isTerminal(status: ChallengeStatus): boolean {
    return status !== 'ACTIVE';
  }

  progressPercent(progress: ChallengeProgress): number | null {
    return progress.targetProgress === null
      ? null
      : Math.max(0, Math.min(100, progress.targetProgress * 100));
  }
}
