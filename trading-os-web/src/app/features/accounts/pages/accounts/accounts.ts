import { AsyncPipe, DatePipe, NgTemplateOutlet } from '@angular/common';
import { Component, signal } from '@angular/core';
import { AccountService } from '../../../../core/services/account.service';
import { Account, AutomaticSynchronizationStatus } from '../../../../core/models/account.model';
import { AccountCard } from '../../components/account-card/account-card';
import { AccountRiskPolicy } from '../../components/account-risk-policy/account-risk-policy';
import { AccountDiagnostics } from '../../components/account-diagnostics/account-diagnostics';
import {
  connectionLabel,
  connectionReason,
  formatRatio,
  providerLabel,
  RISK_RULES,
} from '../../account-labels';
import {
  BehaviorSubject,
  catchError,
  combineLatest,
  map,
  Observable,
  of,
  ReplaySubject,
  shareReplay,
  startWith,
  Subscription,
  switchMap,
  takeWhile,
  timer,
} from 'rxjs';
import { FormControl, FormGroup, ReactiveFormsModule, Validators } from '@angular/forms';
import { BrokerAccountService } from '../../../../core/services/broker-account.service';
import {
  BrokerAccount,
  BrokerAccountReadOnlyStatus,
  CTraderReadOnlyValidation,
  BrokerProvider,
  CTraderAuthorization,
  CTraderMarketDataAuthorizationState,
  CTRADER_PROVIDER_REGISTRATION_REFERENCE,
} from '../../../../core/models/broker-account.model';
import { RiskProfileCatalogEntry } from '../../../../core/models/risk-profile.model';
import { refusalMessage } from '../../../../core/utils/service-refusal';

type RiskProfileState = {
  profiles: RiskProfileCatalogEntry[];
  loading: boolean;
  error: boolean;
};

/** One account on the page: a broker connection, its trading account, or both. */
export type AccountPanel = {
  id: string;
  broker: BrokerAccount | null;
  account: Account | null;
};

export type AccountState = {
  accounts: Account[];
  brokerAccounts: BrokerAccount[];
  panels: AccountPanel[];
  loading: boolean;
  error: boolean;
};

type AccountSources = {
  accounts: Observable<Account[]>;
  brokerAccounts: Observable<BrokerAccount[]>;
};

const NO_ACCOUNTS = { accounts: [], brokerAccounts: [], panels: [] };

const SYNCHRONIZATION_REFRESH_MS = 60_000;

const SYNCHRONIZATION_REASONS: Record<string, string> = {
  AUTHORIZATION_REQUIRED:
    'l’autorisation cTrader a expiré ou a été retirée. Reconnectez le compte.',
  CONNECTION_UNAVAILABLE: 'la connexion au broker est temporairement indisponible.',
  FIRST_SYNCHRONIZATION_REQUIRED: 'synchronisez le compte une première fois avec le bouton.',
  DAILY_LIMIT_REACHED:
    'la limite quotidienne de requêtes automatiques est atteinte. Le bouton reste utilisable.',
};

export type ConnectionFeedback =
  { kind: 'success'; message: string } | { kind: 'error'; message: string } | null;

@Component({
  selector: 'app-accounts',
  imports: [
    AccountCard,
    AccountDiagnostics,
    AccountRiskPolicy,
    AsyncPipe,
    DatePipe,
    NgTemplateOutlet,
    ReactiveFormsModule,
  ],
  templateUrl: './accounts.html',
  styleUrl: './accounts.scss',
})
export class Accounts {
  accounts!: Observable<Account[]>;
  brokerAccounts!: Observable<BrokerAccount[]>;
  riskProfileState!: Observable<RiskProfileState>;

  private readonly accountSources = new ReplaySubject<AccountSources>(1);
  private readonly synchronizationReload = new BehaviorSubject<void>(undefined);

  /** Keeps the displayed accounts until a reload answers, so that open sections stay open. */
  readonly accountState: Observable<AccountState> = this.accountSources.pipe(
    switchMap((sources) =>
      combineLatest(sources).pipe(
        map((loaded) => ({
          ...loaded,
          panels: this.toPanels(loaded.accounts, loaded.brokerAccounts),
          loading: false,
          error: false,
        })),
        catchError(() => of({ ...NO_ACCOUNTS, loading: false, error: true })),
      ),
    ),
    startWith({ ...NO_ACCOUNTS, loading: true, error: false }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  /** The page says when the state cannot be read. */
  readonly synchronizations: Observable<{
    byAccount: Record<string, AutomaticSynchronizationStatus>;
    unavailable: boolean;
  }> = this.synchronizationReload.pipe(
    switchMap(() => timer(0, SYNCHRONIZATION_REFRESH_MS)),
    switchMap(() =>
      this.accountService.automaticSynchronization().pipe(
        map((statuses) => ({
          byAccount: Object.fromEntries(statuses.map((status) => [status.brokerAccountId, status])),
          unavailable: false,
        })),
        catchError(() => of({ byAccount: {}, unavailable: true })),
      ),
    ),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  readonly riskRules = RISK_RULES;
  readonly providerLabel = providerLabel;
  readonly connectionLabel = connectionLabel;
  readonly connectionReason = connectionReason;

  readonly adding = signal(false);
  /** Broker account of the last action: its messages are shown in its panel. */
  readonly feedbackAccountId = signal<string | null>(null);

  readonly connecting = signal(false);
  readonly connectionFeedback = signal<ConnectionFeedback>(null);
  readonly recoveryAccount = signal<BrokerAccount | null>(null);
  readonly revokingAccountId = signal<string | null>(null);
  readonly revokeFeedback = signal<ConnectionFeedback>(null);
  readonly disconnectingAccountId = signal<string | null>(null);
  readonly disconnectFeedback = signal<ConnectionFeedback>(null);
  readonly provisioningAccountId = signal<string | null>(null);
  readonly provisioningFeedback = signal<ConnectionFeedback>(null);
  readonly syncing = signal(false);
  readonly syncFeedback = signal<ConnectionFeedback>(null);
  readonly operationalSyncingAccountId = signal<string | null>(null);
  readonly readOnlyStatusAccountId = signal<string | null>(null);
  readonly readOnlyStatus = signal<BrokerAccountReadOnlyStatus | null>(null);
  readonly readOnlyStatusLoading = signal(false);
  readonly readOnlyStatusError = signal<string | null>(null);
  readonly instrumentValidationAccountId = signal<string | null>(null);
  readonly instrumentValidation = signal<CTraderReadOnlyValidation | null>(null);
  readonly instrumentValidationLoading = signal(false);
  readonly instrumentValidationError = signal<string | null>(null);
  readonly cTraderAuthorization = signal<CTraderAuthorization | null>(null);
  readonly cTraderFlowAccountId = signal<string | null>(null);
  readonly cTraderMarketDataUrl = signal<string | null>(null);
  readonly riskProfileSelection = new FormControl('', { nonNullable: true });
  private cTraderPoll?: Subscription;
  private cTraderMarketDataPoll?: Subscription;

  readonly brokerForm = new FormGroup({
    provider: new FormControl<BrokerProvider>('KRAKEN', { nonNullable: true }),
    executionMode: new FormControl<'LIVE' | 'PAPER'>('LIVE', { nonNullable: true }),
    displayName: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.maxLength(80)],
    }),
    initialCapital: new FormControl<number | null>(null, {
      validators: [Validators.min(0.01)],
    }),
    apiKey: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.minLength(8), Validators.maxLength(256)],
    }),
    apiSecret: new FormControl('', {
      nonNullable: true,
      validators: [Validators.required, Validators.minLength(16), Validators.maxLength(512)],
    }),
    passphrase: new FormControl('', { nonNullable: true, validators: [Validators.maxLength(256)] }),
  });

  constructor(
    private accountService: AccountService,
    private brokerAccountService: BrokerAccountService,
  ) {}

  ngOnInit(): void {
    this.loadAccounts();
    this.loadBrokerAccounts();
    this.loadRiskProfiles();
    this.restoreCTraderAuthorization();
  }

  openAccountForm(): void {
    if (this.lifecycleBusy() || this.recoveryAccount() !== null) return;
    this.beginAction(null);
    this.adding.set(true);
  }

  closeAccountForm(): void {
    if (this.connecting()) return;
    this.resetBrokerForm();
    this.riskProfileSelection.reset('');
    this.connectionFeedback.set(null);
  }

  connectBroker(): void {
    if (this.lifecycleBusy()) {
      return;
    }

    const command = this.brokerForm.getRawValue();
    if (command.provider === 'CTRADER') {
      this.connectCTrader(command.displayName);
      return;
    }
    const recovery = this.recoveryAccount();
    if (recovery) {
      if (this.brokerForm.invalid) {
        this.brokerForm.markAllAsTouched();
        return;
      }
      this.connecting.set(true);
      this.beginAction(recovery.id);
      this.brokerAccountService.connectExisting(recovery.id, this.credentials(command)).subscribe({
        next: (result) => this.handleCredentialResult(result, true),
        error: (error: unknown) => this.handleCredentialError(error),
      });
      return;
    }

    if (command.executionMode === 'PAPER') {
      if (
        !command.displayName ||
        !command.initialCapital ||
        command.initialCapital <= 0 ||
        !this.riskProfileSelection.value
      ) {
        this.brokerForm.controls.displayName.markAsTouched();
        this.brokerForm.controls.initialCapital.markAsTouched();
        this.riskProfileSelection.markAsTouched();
        return;
      }
      this.createPaperAccount(command);
      return;
    }

    if (this.brokerForm.invalid) {
      this.brokerForm.markAllAsTouched();
      return;
    }
    this.connecting.set(true);
    this.beginAction(null);
    this.brokerAccountService.createAndConnect(command).subscribe({
      next: (result) => this.handleCredentialResult(result, false),
      error: (error: unknown) => this.handleCredentialError(error),
    });
  }

  bindCTraderAccount(externalAccountId: string): void {
    const authorization = this.cTraderAuthorization();
    const accountId = this.cTraderFlowAccountId();
    if (this.lifecycleBusy() || !authorization || !accountId || !externalAccountId) return;

    this.beginAction(accountId);
    this.provisioningAccountId.set(accountId);
    this.brokerAccountService
      .bindCTraderAccount(accountId, authorization.attemptId, externalAccountId)
      .pipe(
        switchMap((bound) => {
          this.cTraderAuthorization.set(bound);
          return this.brokerAccountService.provisionTradingAccount(accountId);
        }),
      )
      .subscribe({
        next: () => {
          this.provisioningAccountId.set(null);
          this.provisioningFeedback.set({
            kind: 'success',
            message: 'Le compte cTrader est lié et son compte de trading est créé.',
          });
          this.loadBrokerAccounts();
          this.loadAccounts();
        },
        error: (error: unknown) => {
          this.provisioningAccountId.set(null);
          this.provisioningFeedback.set({
            kind: 'error',
            message: refusalMessage(
              error,
              'Le compte cTrader n’a pas pu être lié ou son compte de trading n’a pas pu être créé.',
            ),
          });
          this.loadBrokerAccounts();
        },
      });
  }

  startCTraderMarketDataAuthorization(accountId = this.cTraderFlowAccountId()): void {
    if (this.lifecycleBusy()) return;
    this.beginAction(accountId);
    this.brokerAccountService.startCTraderMarketDataAuthorization().subscribe({
      next: (start) => {
        this.cTraderMarketDataUrl.set(start.authorizationUrl);
        window.open(
          start.authorizationUrl,
          'ctrader-market-data-oauth',
          'popup,width=720,height=800',
        );
        this.pollCTraderMarketDataAuthorization(start.attemptId, accountId);
      },
      error: (error: unknown) =>
        this.connectionFeedback.set({
          kind: 'error',
          message: refusalMessage(
            error,
            'L’autorisation des données de marché cTrader n’a pas pu être démarrée.',
          ),
        }),
    });
  }

  private pollCTraderMarketDataAuthorization(attemptId: string, accountId: string | null): void {
    this.cTraderMarketDataPoll?.unsubscribe();
    this.cTraderMarketDataPoll = timer(1500, 1500)
      .pipe(
        switchMap(() => this.brokerAccountService.getCTraderMarketDataAuthorization(attemptId)),
        takeWhile((current) => current.status === 'INITIATED', true),
      )
      .subscribe({
        next: (current: CTraderMarketDataAuthorizationState) => {
          if (current.status !== 'INITIATED') {
            this.beginAction(accountId);
            this.connectionFeedback.set({
              kind: current.status === 'COMPLETED' ? 'success' : 'error',
              message:
                current.status === 'COMPLETED'
                  ? 'L’autorisation des données de marché cTrader est terminée.'
                  : 'L’autorisation des données de marché cTrader a échoué ou a expiré.',
            });
          }
        },
        error: (error: unknown) =>
          this.connectionFeedback.set({
            kind: 'error',
            message: refusalMessage(
              error,
              'L’état de l’autorisation des données de marché cTrader n’a pas pu être récupéré.',
            ),
          }),
      });
  }

  startRecovery(account: BrokerAccount): void {
    if (
      this.lifecycleBusy() ||
      this.recoveryAccount() !== null ||
      account.connectionStatus === 'REVOKED' ||
      account.connectionStatus === 'PENDING_VALIDATION' ||
      account.executionMode !== 'LIVE'
    ) {
      return;
    }

    this.adding.set(false);
    this.recoveryAccount.set(account);
    this.beginAction(account.id);
    this.brokerForm.controls.displayName.disable();
    this.brokerForm.controls.executionMode.disable();
    this.brokerForm.controls.initialCapital.disable();
    this.brokerForm.reset({
      provider: 'KRAKEN',
      executionMode: account.executionMode,
      displayName: account.displayName,
      initialCapital: null,
      apiKey: '',
      apiSecret: '',
      passphrase: '',
    });
  }

  cancelRecovery(): void {
    if (this.connecting()) {
      return;
    }
    this.resetBrokerForm();
    this.connectionFeedback.set(null);
  }

  disconnectBrokerAccount(account: BrokerAccount): void {
    if (this.lifecycleBusy() || account.connectionStatus !== 'CONNECTED') {
      return;
    }

    if (!window.confirm(`Déconnecter le compte broker « ${account.displayName} » ?`)) {
      return;
    }

    this.disconnectingAccountId.set(account.id);
    this.beginAction(account.id);
    this.brokerAccountService.disconnect(account.id).subscribe({
      next: () => {
        this.disconnectingAccountId.set(null);
        this.disconnectFeedback.set({
          kind: 'success',
          message: `Le compte broker « ${account.displayName} » a été déconnecté.`,
        });
        this.loadBrokerAccounts();
      },
      error: (error: unknown) => {
        this.disconnectingAccountId.set(null);
        this.disconnectFeedback.set({
          kind: 'error',
          message: refusalMessage(
            error,
            'La déconnexion n’a pas pu être confirmée. Vérifiez l’état du compte.',
          ),
        });
      },
    });
  }

  provisionTradingAccount(brokerAccount: BrokerAccount, accounts: Account[]): void {
    if (
      this.lifecycleBusy() ||
      this.provisioningAccountId() !== null ||
      brokerAccount.connectionStatus !== 'CONNECTED' ||
      this.hasTradingAccount(brokerAccount, accounts)
    ) {
      return;
    }

    this.provisioningAccountId.set(brokerAccount.id);
    this.beginAction(brokerAccount.id);
    this.brokerAccountService.provisionTradingAccount(brokerAccount.id).subscribe({
      next: () => {
        this.provisioningAccountId.set(null);
        this.provisioningFeedback.set({
          kind: 'success',
          message: `Le compte de trading « ${brokerAccount.displayName} » a été créé et synchronisé.`,
        });
        this.loadAccounts();
      },
      error: (error: unknown) => {
        this.provisioningAccountId.set(null);
        this.provisioningFeedback.set({
          kind: 'error',
          message: refusalMessage(
            error,
            'Le compte de trading n’a pas pu être créé. Vérifiez la connexion au broker.',
          ),
        });
      },
    });
  }

  hasTradingAccount(brokerAccount: BrokerAccount, accounts: Account[]): boolean {
    return accounts.some((account) => account.brokerAccountId === brokerAccount.id);
  }

  isPaperPanel(panel: AccountPanel): boolean {
    return panel.broker?.executionMode === 'PAPER';
  }

  /** The restore action leads the panel when the broker no longer accepts the connection. */
  needsReconnection(
    broker: BrokerAccount,
    synchronization: AutomaticSynchronizationStatus | undefined,
  ): boolean {
    return (
      this.canRecover(broker) &&
      (broker.connectionStatus !== 'CONNECTED' ||
        synchronization?.reason === 'AUTHORIZATION_REQUIRED')
    );
  }

  recover(broker: BrokerAccount): void {
    if (this.isCTraderAccount(broker)) {
      this.connectExistingCTrader(broker);
    } else {
      this.startRecovery(broker);
    }
  }

  showsKrakenSynchronization(panels: AccountPanel[]): boolean {
    return (
      panels.length === 0 ||
      panels.some(
        ({ broker }) =>
          !broker || (broker.executionMode === 'LIVE' && !this.isCTraderAccount(broker)),
      )
    );
  }

  hasPanel(panels: AccountPanel[], brokerAccountId: string | null | undefined): boolean {
    return !!brokerAccountId && panels.some((panel) => panel.id === brokerAccountId);
  }

  isCTraderFlowActive(): boolean {
    const status = this.cTraderAuthorization()?.status;
    return status === 'INITIATED' || status === 'ACCOUNT_SELECTION_REQUIRED';
  }

  riskSummary(profile: RiskProfileCatalogEntry): string {
    return this.riskRules
      .map(({ ruleId, label }) => {
        const limit = profile.rules.find((rule) => rule.ruleId === ruleId)?.maximumRatio;
        return `${label} : ${limit === undefined ? 'aucune limite' : formatRatio(limit)}`;
      })
      .join(' · ');
  }

  canRecover(account: BrokerAccount): boolean {
    return (
      account.executionMode === 'LIVE' &&
      account.connectionStatus !== 'REVOKED' &&
      account.connectionStatus !== 'PENDING_VALIDATION'
    );
  }

  isPaper(): boolean {
    return this.brokerForm.controls.executionMode.value === 'PAPER';
  }

  isCTrader(): boolean {
    return this.brokerForm.controls.provider.value === 'CTRADER';
  }

  requiresRiskProfile(): boolean {
    return this.isPaper() || this.isCTrader();
  }

  connectExistingCTrader(account: BrokerAccount): void {
    if (this.lifecycleBusy() || !this.isCTraderAccount(account)) return;
    this.startCTraderAuthorization(account.id);
  }

  isCTraderAccount(account: BrokerAccount): boolean {
    return account.provider === CTRADER_PROVIDER_REGISTRATION_REFERENCE;
  }

  refreshReadOnlyStatus(account: BrokerAccount): void {
    if (
      this.readOnlyStatusLoading() ||
      account.connectionStatus !== 'CONNECTED' ||
      !this.isCTraderAccount(account)
    ) {
      return;
    }

    this.readOnlyStatusAccountId.set(account.id);
    this.readOnlyStatus.set(null);
    this.readOnlyStatusError.set(null);
    this.readOnlyStatusLoading.set(true);
    this.brokerAccountService.getReadOnlyStatus(account.id).subscribe({
      next: (status) => {
        this.readOnlyStatus.set(status);
        this.readOnlyStatusLoading.set(false);
      },
      error: (error: unknown) => {
        this.readOnlyStatus.set(null);
        this.readOnlyStatusError.set(refusalMessage(error, 'Le compte n’a pas pu être lu.'));
        this.readOnlyStatusLoading.set(false);
      },
    });
  }

  validateCTraderInstrument(account: BrokerAccount): void {
    if (
      this.instrumentValidationLoading() ||
      account.connectionStatus !== 'CONNECTED' ||
      !this.isCTraderAccount(account)
    ) {
      return;
    }

    this.instrumentValidationAccountId.set(account.id);
    this.instrumentValidation.set(null);
    this.instrumentValidationError.set(null);
    this.instrumentValidationLoading.set(true);
    this.brokerAccountService.validateCTraderInstrument(account.id, 'EURUSD').subscribe({
      next: (validation) => {
        this.instrumentValidation.set(validation);
        this.instrumentValidationLoading.set(false);
      },
      error: (error: unknown) => {
        this.instrumentValidation.set(null);
        this.instrumentValidationError.set(
          refusalMessage(error, 'Le contrat EURUSD n’a pas pu être récupéré.'),
        );
        this.instrumentValidationLoading.set(false);
      },
    });
  }

  lifecycleBusy(): boolean {
    return (
      this.connecting() ||
      this.revokingAccountId() !== null ||
      this.disconnectingAccountId() !== null ||
      this.provisioningAccountId() !== null ||
      this.readOnlyStatusLoading() ||
      this.instrumentValidationLoading()
    );
  }

  revokeBrokerAccount(account: BrokerAccount): void {
    if (this.lifecycleBusy() || account.connectionStatus === 'REVOKED') {
      return;
    }

    if (!window.confirm(`Révoquer le compte broker « ${account.displayName} » ?`)) {
      return;
    }

    this.revokingAccountId.set(account.id);
    this.beginAction(account.id);
    this.brokerAccountService.revoke(account.id).subscribe({
      next: () => {
        this.revokingAccountId.set(null);
        this.revokeFeedback.set({
          kind: 'success',
          message: `Le compte broker « ${account.displayName} » a été révoqué.`,
        });
        this.loadBrokerAccounts();
      },
      error: (error: unknown) => {
        this.revokingAccountId.set(null);
        this.revokeFeedback.set({
          kind: 'error',
          message: refusalMessage(
            error,
            'La révocation n’a pas pu être confirmée. Vérifiez l’état du compte.',
          ),
        });
      },
    });
  }

  private createPaperAccount(command: {
    provider: BrokerProvider;
    executionMode: 'LIVE' | 'PAPER';
    displayName: string;
    initialCapital: number | null;
    apiKey: string;
    apiSecret: string;
    passphrase: string;
  }): void {
    const riskProfile = this.selectedRiskProfile();
    this.connecting.set(true);
    this.beginAction(null);
    this.brokerAccountService
      .createPaper({
        provider: command.provider,
        displayName: command.displayName,
        initialCapital: command.initialCapital!,
        riskProfile,
      })
      .subscribe({
        next: () => {
          this.connecting.set(false);
          this.connectionFeedback.set({
            kind: 'success',
            message: 'Compte PAPER créé. Le capital initial est disponible pour le trading simulé.',
          });
          this.resetBrokerForm();
          this.riskProfileSelection.reset('');
          this.loadBrokerAccounts();
          this.loadAccounts();
        },
        error: (error: unknown) => {
          this.connecting.set(false);
          this.connectionFeedback.set({
            kind: 'error',
            message: refusalMessage(
              error,
              'Le compte PAPER n’a pas pu être créé. La politique sélectionnée est peut-être devenue indisponible. Rechargez les politiques puis réessayez.',
            ),
          });
        },
      });
  }

  private selectedRiskProfile(): { profileId: string; semanticVersion: string } {
    const [profileId, semanticVersion] = this.riskProfileSelection.value.split('::');
    return { profileId, semanticVersion };
  }

  private connectCTrader(displayName: string): void {
    if (!displayName.trim() || !this.riskProfileSelection.value) {
      this.brokerForm.controls.displayName.markAsTouched();
      this.riskProfileSelection.markAsTouched();
      return;
    }
    this.connecting.set(true);
    this.beginAction(null);
    this.brokerAccountService
      .createCTrader(displayName.trim(), this.selectedRiskProfile())
      .pipe(
        switchMap((account) => {
          this.cTraderFlowAccountId.set(account.id);
          return this.brokerAccountService.startCTraderAuthorization(account.id);
        }),
      )
      .subscribe({
        next: (authorization) => {
          this.connecting.set(false);
          this.resetBrokerForm();
          this.riskProfileSelection.reset('');
          this.handleCTraderAuthorization(authorization);
        },
        error: (error: unknown) => {
          this.connecting.set(false);
          this.connectionFeedback.set({
            kind: 'error',
            message: refusalMessage(
              error,
              'Le compte cTrader n’a pas pu être créé ou l’autorisation n’a pas démarré.',
            ),
          });
        },
      });
  }

  private startCTraderAuthorization(accountId: string): void {
    if (this.lifecycleBusy()) return;
    this.connecting.set(true);
    this.beginAction(accountId);
    this.cTraderFlowAccountId.set(accountId);
    this.brokerAccountService.startCTraderAuthorization(accountId).subscribe({
      next: (authorization) => {
        this.connecting.set(false);
        this.handleCTraderAuthorization(authorization);
      },
      error: (error: unknown) => {
        this.connecting.set(false);
        this.connectionFeedback.set({
          kind: 'error',
          message: refusalMessage(error, 'L’autorisation cTrader n’a pas pu être démarrée.'),
        });
      },
    });
  }

  private handleCTraderAuthorization(authorization: CTraderAuthorization): void {
    this.cTraderAuthorization.set(authorization);
    localStorage.setItem('ctrader-flow-account-id', this.cTraderFlowAccountId() ?? '');
    localStorage.setItem('ctrader-attempt-id', authorization.attemptId);
    if (authorization.authorizationUrl) {
      window.open(authorization.authorizationUrl, 'ctrader-oauth', 'popup,width=720,height=800');
    }
    if (authorization.status === 'INITIATED') {
      this.pollCTraderAuthorization(authorization);
    }
  }

  private restoreCTraderAuthorization(): void {
    const accountId = localStorage.getItem('ctrader-flow-account-id');
    const attemptId = localStorage.getItem('ctrader-attempt-id');
    if (!accountId || !attemptId) return;
    this.cTraderFlowAccountId.set(accountId);
    const status$ = this.brokerAccountService.getCTraderAuthorization(accountId, attemptId);
    if (!status$) return;
    status$.subscribe({
      next: (authorization) => {
        this.handleCTraderAuthorization(authorization);
      },
      error: () => {
        localStorage.removeItem('ctrader-flow-account-id');
        localStorage.removeItem('ctrader-attempt-id');
      },
    });
  }

  private pollCTraderAuthorization(authorization: CTraderAuthorization): void {
    const accountId = this.cTraderFlowAccountId();
    if (!accountId) return;
    this.cTraderPoll?.unsubscribe();
    this.cTraderPoll = timer(1500, 1500)
      .pipe(
        switchMap(() =>
          this.brokerAccountService.getCTraderAuthorization(accountId, authorization.attemptId),
        ),
        takeWhile((current) => current.status === 'INITIATED', true),
      )
      .subscribe({
        next: (current) => {
          this.cTraderAuthorization.set(current);
          if (current.status !== 'ACCOUNT_SELECTION_REQUIRED') {
            this.beginAction(accountId);
            this.connectionFeedback.set({
              kind: current.status === 'BOUND' ? 'success' : 'error',
              message: current.safeMessage,
            });
          }
        },
        error: (error: unknown) =>
          this.connectionFeedback.set({
            kind: 'error',
            message: refusalMessage(
              error,
              'L’état de l’autorisation cTrader n’a pas pu être récupéré.',
            ),
          }),
      });
  }

  private loadRiskProfiles(): void {
    this.riskProfileState = this.brokerAccountService.eligibleRiskProfiles().pipe(
      map((profiles) => ({ profiles, loading: false, error: false })),
      startWith({ profiles: [], loading: true, error: false }),
      catchError(() => of({ profiles: [], loading: false, error: true })),
      shareReplay({ bufferSize: 1, refCount: true }),
    );
  }

  riskProfileKey(profile: RiskProfileCatalogEntry): string {
    return `${profile.profileId}::${profile.semanticVersion}`;
  }

  sync(): void {
    if (this.syncing()) {
      return;
    }
    this.syncing.set(true);
    this.beginAction(null);

    this.accountService.synchronize().subscribe({
      next: () => {
        this.syncing.set(false);
        this.syncFeedback.set({ kind: 'success', message: 'Synchronisation réussie.' });
        this.loadAccounts();
      },
      error: (error: unknown) => {
        this.syncing.set(false);
        this.syncFeedback.set({ kind: 'error', message: this.synchronizationError(error) });
      },
    });
  }

  synchronizeOperationalAccount(account: Account): void {
    if (this.operationalSyncingAccountId() !== null || !account.brokerAccountId) return;
    this.operationalSyncingAccountId.set(account.brokerAccountId);
    this.beginAction(account.brokerAccountId);
    this.accountService.synchronizeAccount(account.brokerAccountId).subscribe({
      next: (result) => {
        this.operationalSyncingAccountId.set(null);
        this.syncFeedback.set({
          kind: 'success',
          message:
            result.completeness === 'COMPLETE' && result.unavailabilityReasons.length === 0
              ? 'Le compte est synchronisé. Aucun ordre n’est envoyé.'
              : 'Le compte est synchronisé, mais il manque des données. Aucun ordre n’est envoyé.',
        });
        this.loadAccounts();
      },
      error: (error: unknown) => {
        this.operationalSyncingAccountId.set(null);
        this.syncFeedback.set({ kind: 'error', message: this.synchronizationError(error) });
      },
    });
  }

  synchronizationLabel(status: AutomaticSynchronizationStatus): string {
    if (status.state === 'DISABLED') return 'Synchronisation automatique désactivée.';
    if (status.state === 'PAUSED') {
      const reason = SYNCHRONIZATION_REASONS[status.reason ?? ''] ?? 'raison inconnue.';
      return `Synchronisation automatique en pause : ${reason}`;
    }
    return status.reason === 'LAST_ATTEMPT_FAILED'
      ? 'La dernière synchronisation automatique a échoué.'
      : 'Synchronisation automatique active.';
  }

  private synchronizationError(error: unknown): string {
    return refusalMessage(error, 'La synchronisation n’a pas pu être confirmée.');
  }

  private loadBrokerAccounts(): void {
    this.brokerAccounts = this.brokerAccountService.list().pipe(
      map((accounts) => accounts.filter((account) => account.connectionStatus !== 'REVOKED')),
      shareReplay({ bufferSize: 1, refCount: true }),
    );
    this.refreshAccountState();
  }

  private clearSensitiveFields(): void {
    this.brokerForm.controls.apiKey.setValue('');
    this.brokerForm.controls.apiSecret.setValue('');
    this.brokerForm.controls.passphrase.setValue('');
  }

  private credentials(command: { apiKey: string; apiSecret: string; passphrase: string }): {
    apiKey: string;
    apiSecret: string;
    passphrase?: string;
  } {
    return {
      apiKey: command.apiKey,
      apiSecret: command.apiSecret,
      passphrase: command.passphrase || undefined,
    };
  }

  private handleCredentialResult(
    result: { outcome: string; safeMessage: string },
    recovery: boolean,
  ): void {
    this.connecting.set(false);
    if (result.outcome === 'VALID') {
      this.connectionFeedback.set({
        kind: 'success',
        message: recovery
          ? `Connexion Kraken rétablie — ${result.safeMessage || 'Clés validées'}.`
          : `Connexion Kraken réussie — ${result.safeMessage || 'Clés validées'}. Vous pouvez maintenant synchroniser vos comptes.`,
      });
      this.resetBrokerForm();
      this.loadBrokerAccounts();
      return;
    }
    this.connectionFeedback.set({
      kind: 'error',
      message:
        result.safeMessage ||
        "La connexion broker n'a pas pu être validée. Vérifiez vos clés API puis réessayez.",
    });
    this.clearSensitiveFields();
  }

  private handleCredentialError(error: unknown): void {
    this.connecting.set(false);
    this.connectionFeedback.set({
      kind: 'error',
      message: refusalMessage(
        error,
        'La connexion broker n’a pas pu être confirmée. Vérifiez l’état du compte avant de recommencer.',
      ),
    });
    this.clearSensitiveFields();
  }

  private resetBrokerForm(): void {
    this.adding.set(false);
    this.recoveryAccount.set(null);
    this.brokerForm.enable();
    this.brokerForm.reset({
      provider: 'KRAKEN',
      executionMode: 'LIVE',
      displayName: '',
      initialCapital: null,
      apiKey: '',
      apiSecret: '',
      passphrase: '',
    });
  }

  private loadAccounts(): void {
    this.accounts = this.accountService
      .getAccounts()
      .pipe(shareReplay({ bufferSize: 1, refCount: true }));
    this.synchronizationReload.next();
    this.refreshAccountState();
  }

  /** Messages belong to one action at a time, so an old one never moves to another account. */
  private beginAction(brokerAccountId: string | null): void {
    this.feedbackAccountId.set(brokerAccountId);
    this.connectionFeedback.set(null);
    this.revokeFeedback.set(null);
    this.disconnectFeedback.set(null);
    this.provisioningFeedback.set(null);
    this.syncFeedback.set(null);
    this.cTraderMarketDataUrl.set(null);
  }

  private toPanels(accounts: Account[], brokerAccounts: BrokerAccount[]): AccountPanel[] {
    const linked = brokerAccounts.map((broker) => ({
      id: broker.id,
      broker,
      account: accounts.find((account) => account.brokerAccountId === broker.id) ?? null,
    }));
    const unlinked = accounts
      .filter((account) => !brokerAccounts.some((broker) => broker.id === account.brokerAccountId))
      .map((account) => ({
        id: account.brokerAccountId ?? account.accountId,
        broker: null,
        account,
      }));
    return [...linked, ...unlinked];
  }

  private refreshAccountState(): void {
    if (!this.accounts || !this.brokerAccounts) {
      return;
    }
    this.accountSources.next({ accounts: this.accounts, brokerAccounts: this.brokerAccounts });
  }
}
