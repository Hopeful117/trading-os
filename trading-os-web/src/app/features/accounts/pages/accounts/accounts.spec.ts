import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Accounts } from './accounts';
import { AccountService } from '../../../../core/services/account.service';
import { BehaviorSubject, NEVER, of, Subject, throwError } from 'rxjs';
import { BrokerAccountService } from '../../../../core/services/broker-account.service';
import { Account } from '../../../../core/models/account.model';
import { BrokerAccount } from '../../../../core/models/broker-account.model';

describe('Accounts', () => {
  let component: Accounts;
  let fixture: ComponentFixture<Accounts>;
  let accountService: {
    getAccounts: ReturnType<typeof vi.fn>;
    synchronize: ReturnType<typeof vi.fn>;
    synchronizeAccount: ReturnType<typeof vi.fn>;
    automaticSynchronization: ReturnType<typeof vi.fn>;
  };
  let brokerAccountService: {
    list: ReturnType<typeof vi.fn>;
    getReadOnlyStatus: ReturnType<typeof vi.fn>;
    eligibleRiskProfiles: ReturnType<typeof vi.fn>;
    accountRiskPolicy: ReturnType<typeof vi.fn>;
    createPaper: ReturnType<typeof vi.fn>;
    createAndConnect: ReturnType<typeof vi.fn>;
    connectExisting: ReturnType<typeof vi.fn>;
    createCTrader: ReturnType<typeof vi.fn>;
    startCTraderAuthorization: ReturnType<typeof vi.fn>;
    getCTraderAuthorization: ReturnType<typeof vi.fn>;
    bindCTraderAccount: ReturnType<typeof vi.fn>;
    startCTraderMarketDataAuthorization: ReturnType<typeof vi.fn>;
    getCTraderMarketDataAuthorization: ReturnType<typeof vi.fn>;
    provisionTradingAccount: ReturnType<typeof vi.fn>;
    disconnect: ReturnType<typeof vi.fn>;
    revoke: ReturnType<typeof vi.fn>;
  };
  let accounts: BehaviorSubject<Account[]>;
  let brokerAccounts: BehaviorSubject<BrokerAccount[]>;

  beforeEach(async () => {
    accounts = new BehaviorSubject<Account[]>([]);
    brokerAccounts = new BehaviorSubject<BrokerAccount[]>([]);
    accountService = {
      automaticSynchronization: vi.fn(() => of([])),
      getAccounts: vi.fn(() => accounts),
      synchronize: vi.fn(() => of('Accounts synchronized successfully')),
      synchronizeAccount: vi.fn(() =>
        of({
          brokerAccountId: 'broker-account-1',
          status: 'SYNCED_PARTIAL',
          observedAt: '2026-11-05T00:00:00Z',
          completedAt: '2026-11-05T00:00:01Z',
          completeness: 'INCOMPLETE',
          freshness: 'FRESH',
          positionAvailability: 'AVAILABLE_EMPTY',
          orderAvailability: 'AVAILABLE_EMPTY',
          pnlAvailability: 'AVAILABLE_EMPTY',
          dealAvailability: 'UNAVAILABLE_OR_ABSENT',
          persistedCapabilities: ['ACCOUNT_FACTS', 'BALANCES'],
          unavailabilityReasons: ['EQUITY_UNAVAILABLE'],
          diagnosticOnly: true,
        }),
      ),
    };
    brokerAccountService = {
      list: vi.fn(() => brokerAccounts),
      getReadOnlyStatus: vi.fn(),
      eligibleRiskProfiles: vi.fn(() => of([])),
      accountRiskPolicy: vi.fn(() => NEVER),
      createPaper: vi.fn(() => of({ executionMode: 'PAPER' })),
      createAndConnect: vi.fn(() => of({ outcome: 'VALID', safeMessage: 'Connexion réussie.' })),
      connectExisting: vi.fn(() => of({ outcome: 'VALID', safeMessage: 'Connexion réussie.' })),
      createCTrader: vi.fn(() => of({ id: 'ctrader-account-1', provider: 'CTRADER' })),
      startCTraderAuthorization: vi.fn(() =>
        of({
          attemptId: 'attempt-1',
          authorizationUrl: 'https://id.ctrader.com/authorize',
          status: 'ACCOUNT_SELECTION_REQUIRED',
          discoveredAccountIds: ['49289512'],
          selectedExternalAccountId: null,
          expiresAt: '2026-10-27T10:00:00Z',
          safeMessage: 'Select an account',
        }),
      ),
      getCTraderAuthorization: vi.fn(),
      bindCTraderAccount: vi.fn(() => of({ status: 'BOUND' })),
      startCTraderMarketDataAuthorization: vi.fn(() =>
        of({
          attemptId: 'market-data-attempt-1',
          authorizationUrl: 'https://id.ctrader.com/authorize',
        }),
      ),
      getCTraderMarketDataAuthorization: vi.fn(),
      provisionTradingAccount: vi.fn(() => of({ accountId: 'trading-account-1' })),
      disconnect: vi.fn(() => of(brokerAccount('account-1', 'DISCONNECTED'))),
      revoke: vi.fn(() => of(void 0)),
    };
    await TestBed.configureTestingModule({
      imports: [Accounts],
      providers: [
        { provide: AccountService, useValue: accountService },
        { provide: BrokerAccountService, useValue: brokerAccountService },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(Accounts);
    component = fixture.componentInstance;
    await fixture.whenStable();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('explains that execution mode is an execution boundary, not real-money status', () => {
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-mode-help"]')?.textContent,
    ).toContain('LIVE signifie que le compte est connecté à un broker externe');
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-mode-help"]')?.textContent,
    ).toContain('ne signifie pas nécessairement argent réel');
  });

  it('should load accounts on init', () => {
    expect(accountService.getAccounts).toHaveBeenCalled();
  });

  it('should load broker accounts on init', () => {
    expect(brokerAccountService.list).toHaveBeenCalled();
  });

  it('does not request read-only status before the user action and prevents duplicates while pending', () => {
    const account = brokerAccount('ctrader-account-1', 'CONNECTED');
    account.provider = '3d6c3f0a-8d2d-4f4d-9a4c-7a2e1b5c9012';
    const pending = new Subject<unknown>();
    brokerAccountService.getReadOnlyStatus.mockReturnValue(pending);

    expect(brokerAccountService.getReadOnlyStatus).not.toHaveBeenCalled();
    component.refreshReadOnlyStatus(account);
    component.refreshReadOnlyStatus(account);

    expect(brokerAccountService.getReadOnlyStatus).toHaveBeenCalledTimes(1);
    expect(component.readOnlyStatusLoading()).toBe(true);
    expect(component.lifecycleBusy()).toBe(true);
    pending.next({ status: 'CONNECTED_BUT_FACTS_INCOMPLETE' });
    pending.complete();
    expect(component.readOnlyStatusLoading()).toBe(false);
    expect(component.lifecycleBusy()).toBe(false);
  });

  it('renders the cTrader refresh action and its incomplete result after a user click', async () => {
    const account = brokerAccount('ctrader-account-1', 'CONNECTED');
    account.provider = '3d6c3f0a-8d2d-4f4d-9a4c-7a2e1b5c9012';
    const pending = new Subject<unknown>();
    brokerAccountService.getReadOnlyStatus.mockReturnValue(pending);
    brokerAccounts.next([account]);
    await fixture.whenStable();
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector(
      '[data-testid="read-only-status-button"]',
    ) as HTMLButtonElement;
    expect(button).not.toBeNull();
    expect(brokerAccountService.getReadOnlyStatus).not.toHaveBeenCalled();

    button.click();
    expect(brokerAccountService.getReadOnlyStatus).toHaveBeenCalledTimes(1);
    fixture.detectChanges();
    expect(button.disabled).toBe(true);

    pending.next({
      status: 'CONNECTED_BUT_FACTS_INCOMPLETE',
      executionAllowed: false,
      riskEvaluationAllowed: false,
      snapshot: { completeness: 'INCOMPLETE', freshness: 'FRESH' },
    });
    pending.complete();
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="read-only-status-result"]')?.textContent,
    ).toContain('CONNECTED_BUT_FACTS_INCOMPLETE');
    expect(button.disabled).toBe(false);
  });

  it('renders a fail-closed error after the rendered refresh action fails', async () => {
    const account = brokerAccount('ctrader-account-1', 'CONNECTED');
    account.provider = '3d6c3f0a-8d2d-4f4d-9a4c-7a2e1b5c9012';
    const pending = new Subject<unknown>();
    brokerAccountService.getReadOnlyStatus.mockReturnValue(pending);
    brokerAccounts.next([account]);
    await fixture.whenStable();
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector(
      '[data-testid="read-only-status-button"]',
    ) as HTMLButtonElement;
    button.click();
    pending.error(new Error('failed'));
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="read-only-status-error"]'),
    ).not.toBeNull();
    expect(button.disabled).toBe(false);
  });

  it('releases read-only loading state and shows fail-closed error feedback', () => {
    const account = brokerAccount('ctrader-account-1', 'CONNECTED');
    account.provider = '3d6c3f0a-8d2d-4f4d-9a4c-7a2e1b5c9012';
    brokerAccountService.getReadOnlyStatus.mockReturnValue(throwError(() => new Error('failed')));
    component.refreshReadOnlyStatus(account);

    expect(component.readOnlyStatus()).toBeNull();
    expect(component.readOnlyStatusLoading()).toBe(false);
    expect(component.readOnlyStatusError()).toBe('Le compte n’a pas pu être lu.');
  });

  it('loads eligible risk profiles on init', () => {
    expect(brokerAccountService.eligibleRiskProfiles).toHaveBeenCalled();
  });

  it('shows an actionable empty state when no PAPER profile is available', () => {
    component.brokerForm.controls.executionMode.setValue('PAPER');
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="risk-profile-empty"]'),
    ).not.toBeNull();
    expect(
      (
        fixture.nativeElement.querySelector(
          '[data-testid="create-account-button"]',
        ) as HTMLButtonElement
      ).disabled,
    ).toBe(true);
  });

  it('shows an actionable catalog error state', () => {
    component.riskProfileState = of({ profiles: [], loading: false, error: true });
    component.brokerForm.controls.executionMode.setValue('PAPER');
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="risk-profile-error"]'),
    ).not.toBeNull();
  });

  it('shows visible success feedback in the DOM after connecting a broker', async () => {
    component.brokerForm.setValue({
      provider: 'KRAKEN',
      executionMode: 'LIVE',
      displayName: 'My Kraken',
      initialCapital: null,
      apiKey: 'a'.repeat(8),
      apiSecret: 'b'.repeat(16),
      passphrase: '',
    });

    component.connectBroker();
    await fixture.whenStable();
    fixture.detectChanges();

    const feedback = fixture.nativeElement.querySelector(
      '[data-testid="connection-feedback"]',
    ) as HTMLElement | null;
    expect(feedback).not.toBeNull();
    expect(feedback!.classList.contains('success')).toBe(true);
    expect(feedback!.textContent).toContain('Connexion Kraken réussie');
    expect(component.connecting()).toBe(false);
    expect(component.brokerForm.getRawValue()).toEqual({
      provider: 'KRAKEN',
      executionMode: 'LIVE',
      displayName: '',
      initialCapital: null,
      apiKey: '',
      apiSecret: '',
      passphrase: '',
    });
    expect(brokerAccountService.list).toHaveBeenCalledTimes(2);
  });

  it('starts the guided cTrader authorization without requesting API credentials', async () => {
    vi.spyOn(window, 'open').mockReturnValue(null);
    component.brokerForm.patchValue({
      provider: 'CTRADER',
      executionMode: 'LIVE',
      displayName: 'FTMO cTrader',
    });
    component.riskProfileSelection.setValue('profile-1::1.0.0');

    component.connectBroker();
    await fixture.whenStable();

    expect(brokerAccountService.createCTrader).toHaveBeenCalledWith('FTMO cTrader', {
      profileId: 'profile-1',
      semanticVersion: '1.0.0',
    });
    expect(brokerAccountService.startCTraderAuthorization).toHaveBeenCalledWith(
      'ctrader-account-1',
    );
    expect(window.open).toHaveBeenCalledWith(
      'https://id.ctrader.com/authorize',
      'ctrader-oauth',
      'popup,width=720,height=800',
    );
  });

  it('requires a risk policy before connecting cTrader', () => {
    component.riskProfileState = of({
      profiles: [
        {
          profileId: 'profile-1',
          semanticVersion: '1.0.0',
          policyId: 'FTMO_2STEP_50K_RISK',
          policyVersion: '1.0.0',
          authority: 'PROP_FIRM',
          createdAt: '2026-10-24T10:00:00Z',
          provenance: 'test',
          rules: [],
        },
      ],
      loading: false,
      error: false,
    });
    component.brokerForm.patchValue({ provider: 'CTRADER', displayName: 'FTMO cTrader' });
    fixture.detectChanges();

    const button = () =>
      fixture.nativeElement.querySelector(
        '[data-testid="create-account-button"]',
      ) as HTMLButtonElement;
    const select = fixture.nativeElement.querySelector(
      '[data-testid="risk-profile-select"]',
    ) as HTMLSelectElement;
    expect(button().disabled).toBe(true);
    expect(fixture.nativeElement.querySelector('[data-testid="initial-capital-input"]')).toBeNull();
    expect(fixture.nativeElement.querySelector('[formControlName="apiKey"]')).toBeNull();

    component.connectBroker();
    expect(brokerAccountService.createCTrader).not.toHaveBeenCalled();

    select.value = 'profile-1::1.0.0';
    select.dispatchEvent(new Event('change'));
    fixture.detectChanges();
    expect(button().disabled).toBe(false);
  });

  it('explains why cTrader cannot be connected when no risk policy exists', () => {
    component.brokerForm.controls.provider.setValue('CTRADER');
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="risk-profile-empty"]'),
    ).not.toBeNull();
  });

  it('does not ask for a risk policy when connecting Kraken LIVE', () => {
    expect(fixture.nativeElement.querySelector('[data-testid="risk-profile-empty"]')).toBeNull();
    expect(fixture.nativeElement.querySelector('[formControlName="apiKey"]')).not.toBeNull();
  });

  it('shows discovered cTrader accounts for explicit selection', () => {
    component.cTraderFlowAccountId.set('ctrader-account-1');
    component.cTraderAuthorization.set({
      attemptId: 'attempt-1',
      authorizationUrl: null,
      status: 'ACCOUNT_SELECTION_REQUIRED',
      discoveredAccountIds: ['49289512'],
      selectedExternalAccountId: null,
      expiresAt: '2026-10-27T10:00:00Z',
      safeMessage: 'Select an account',
    });
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="ctrader-account-option"]'),
    ).not.toBeNull();
  });

  it('clears stale authorization feedback when binding a cTrader account succeeds', async () => {
    component.cTraderFlowAccountId.set('ctrader-account-1');
    component.cTraderAuthorization.set({
      attemptId: 'attempt-1',
      authorizationUrl: null,
      status: 'ACCOUNT_SELECTION_REQUIRED',
      discoveredAccountIds: ['new-account'],
      selectedExternalAccountId: null,
      expiresAt: '2026-10-27T10:00:00Z',
      safeMessage: 'Select an account',
    });
    component.connectionFeedback.set({ kind: 'error', message: 'Ancien échec OAuth' });

    component.bindCTraderAccount('new-account');
    await fixture.whenStable();

    expect(component.connectionFeedback()).toBeNull();
    expect(component.provisioningFeedback()?.kind).toBe('success');
  });

  it('shows visible error feedback and clears sensitive fields when connection fails', async () => {
    brokerAccountService.createAndConnect.mockReturnValue(throwError(() => new Error('fail')));

    component.brokerForm.setValue({
      provider: 'KRAKEN',
      executionMode: 'LIVE',
      displayName: 'Test',
      initialCapital: null,
      apiKey: 'a'.repeat(8),
      apiSecret: 'b'.repeat(16),
      passphrase: 'secret',
    });

    component.connectBroker();
    await fixture.whenStable();
    fixture.detectChanges();

    const feedback = fixture.nativeElement.querySelector(
      '[data-testid="connection-feedback"]',
    ) as HTMLElement | null;
    expect(feedback).not.toBeNull();
    expect(feedback!.classList.contains('error')).toBe(true);
    expect(component.brokerForm.controls.apiKey.value).toBe('');
    expect(component.brokerForm.controls.apiSecret.value).toBe('');
    expect(component.brokerForm.controls.passphrase.value).toBe('');
  });

  it('treats non-VALID outcome as visible error even when HTTP returns 200', async () => {
    brokerAccountService.createAndConnect.mockReturnValue(
      of({
        outcome: 'INVALID_CREDENTIALS',
        connectionStatus: 'INVALID_CREDENTIALS',
        missingPermissions: [],
        validatedAt: new Date().toISOString(),
        safeMessage: 'Broker rejected the credentials.',
      }),
    );

    component.brokerForm.setValue({
      provider: 'KRAKEN',
      executionMode: 'LIVE',
      displayName: 'Test',
      initialCapital: null,
      apiKey: 'a'.repeat(8),
      apiSecret: 'b'.repeat(16),
      passphrase: '',
    });

    component.connectBroker();
    await fixture.whenStable();
    fixture.detectChanges();

    const feedback = fixture.nativeElement.querySelector(
      '[data-testid="connection-feedback"]',
    ) as HTMLElement | null;
    expect(feedback).not.toBeNull();
    expect(feedback!.classList.contains('error')).toBe(true);
    expect(feedback!.textContent).toContain('Broker rejected the credentials.');
    expect(feedback!.textContent).not.toContain('réussie');
    expect(component.brokerForm.controls.apiKey.value).toBe('');
  });

  it('does not submit when form is invalid', () => {
    component.brokerForm.reset();
    component.connectBroker();

    expect(brokerAccountService.createAndConnect).not.toHaveBeenCalled();
    expect(component.connecting()).toBe(false);
  });

  it('prevents double submit while a connection request is in flight', () => {
    brokerAccountService.createAndConnect.mockReturnValue(
      new BehaviorSubject({ outcome: 'VALID', safeMessage: '' }),
    );

    component.brokerForm.setValue({
      provider: 'KRAKEN',
      executionMode: 'LIVE',
      displayName: 'Test',
      initialCapital: null,
      apiKey: 'a'.repeat(8),
      apiSecret: 'b'.repeat(16),
      passphrase: '',
    });

    component.connectBroker();
    component.connectBroker();

    expect(brokerAccountService.createAndConnect).toHaveBeenCalledTimes(1);
  });

  it('recovers an existing LIVE account through the existing-account endpoint', async () => {
    const account = brokerAccount('account-1', 'DISCONNECTED');

    component.startRecovery(account);
    component.brokerForm.controls.apiKey.setValue('a'.repeat(8));
    component.brokerForm.controls.apiSecret.setValue('b'.repeat(16));
    component.brokerForm.controls.passphrase.setValue('passphrase');

    component.connectBroker();
    await fixture.whenStable();

    expect(brokerAccountService.connectExisting).toHaveBeenCalledWith('account-1', {
      apiKey: 'a'.repeat(8),
      apiSecret: 'b'.repeat(16),
      passphrase: 'passphrase',
    });
    expect(brokerAccountService.createAndConnect).not.toHaveBeenCalled();
    expect(component.recoveryAccount()).toBeNull();
    expect(component.brokerForm.controls.apiSecret.value).toBe('');
    expect(component.connectionFeedback()?.kind).toBe('success');
  });

  it('cancels existing-account recovery without submitting credentials', () => {
    const account = brokerAccount('account-1', 'INVALID_CREDENTIALS');

    component.startRecovery(account);
    component.brokerForm.controls.apiKey.setValue('a'.repeat(8));
    component.cancelRecovery();

    expect(brokerAccountService.connectExisting).not.toHaveBeenCalled();
    expect(component.recoveryAccount()).toBeNull();
    expect(component.brokerForm.controls.apiKey.value).toBe('');
  });

  it('clears sensitive fields when existing-account recovery fails', async () => {
    brokerAccountService.connectExisting.mockReturnValue(throwError(() => new Error('fail')));
    component.startRecovery(brokerAccount('account-1', 'DISCONNECTED'));
    component.brokerForm.controls.apiKey.setValue('a'.repeat(8));
    component.brokerForm.controls.apiSecret.setValue('b'.repeat(16));
    component.brokerForm.controls.passphrase.setValue('secret');

    component.connectBroker();
    await fixture.whenStable();

    expect(component.brokerForm.controls.apiKey.value).toBe('');
    expect(component.brokerForm.controls.apiSecret.value).toBe('');
    expect(component.brokerForm.controls.passphrase.value).toBe('');
    expect(component.connectionFeedback()?.kind).toBe('error');
  });

  it('disconnects a connected account only after confirmation', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    const account = brokerAccount('account-1', 'CONNECTED');

    component.disconnectBrokerAccount(account);
    await fixture.whenStable();

    expect(brokerAccountService.disconnect).toHaveBeenCalledWith('account-1');
    expect(component.disconnectingAccountId()).toBeNull();
    expect(component.disconnectFeedback()).toEqual({
      kind: 'success',
      message: 'Le compte broker « Test account » a été déconnecté.',
    });
  });

  it('does not expose recovery or disconnect actions for revoked accounts', () => {
    const account = brokerAccount('account-1', 'REVOKED');

    expect(component.canRecover(account)).toBe(false);
    component.startRecovery(account);
    component.disconnectBrokerAccount(account);

    expect(brokerAccountService.connectExisting).not.toHaveBeenCalled();
    expect(brokerAccountService.disconnect).not.toHaveBeenCalled();
  });

  it('does not replace an active recovery form when another account is selected', () => {
    const first = brokerAccount('account-1', 'DISCONNECTED');
    const second = brokerAccount('account-2', 'INVALID_CREDENTIALS');

    component.startRecovery(first);
    component.brokerForm.controls.apiKey.setValue('a'.repeat(8));
    component.startRecovery(second);

    expect(component.recoveryAccount()?.id).toBe('account-1');
    expect(component.brokerForm.controls.apiKey.value).toBe('a'.repeat(8));
  });

  it('blocks conflicting lifecycle operations while one operation is pending', () => {
    const pending = new Subject<void>();
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    brokerAccountService.disconnect.mockReturnValue(pending);
    const account = brokerAccount('account-1', 'CONNECTED');

    component.disconnectBrokerAccount(account);
    component.revokeBrokerAccount(account);
    component.startRecovery(account);

    expect(brokerAccountService.disconnect).toHaveBeenCalledTimes(1);
    expect(brokerAccountService.revoke).not.toHaveBeenCalled();
    expect(component.recoveryAccount()).toBeNull();
    pending.next();
    pending.complete();
  });

  it('shows visible success feedback and reloads accounts on sync success', async () => {
    component.sync();
    await fixture.whenStable();
    fixture.detectChanges();

    const feedback = fixture.nativeElement.querySelector(
      '[data-testid="sync-feedback"]',
    ) as HTMLElement | null;
    expect(feedback).not.toBeNull();
    expect(feedback!.classList.contains('success')).toBe(true);
    expect(accountService.synchronize).toHaveBeenCalled();
    expect(accountService.getAccounts).toHaveBeenCalledTimes(2);
  });

  it('says when the automatic synchronization cannot be read', async () => {
    accountService.automaticSynchronization.mockReturnValue(throwError(() => new Error('down')));
    fixture = TestBed.createComponent(Accounts);
    await fixture.whenStable();
    await new Promise((resolve) => setTimeout(resolve, 10));
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="synchronizations-unavailable"]'),
    ).not.toBeNull();
  });

  it('gives the reason of the service when a disconnection is refused', () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    brokerAccountService.disconnect.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'ANY',
              detail: 'Une position est encore ouverte.',
              nextStep: 'ACT_FIRST',
            },
          }),
      ),
    );
    component.disconnectBrokerAccount(brokerAccount('broker-1', 'CONNECTED'));

    expect(component.disconnectFeedback()?.message).toBe('Une position est encore ouverte.');
  });

  it('shows visible error feedback on sync failure', async () => {
    accountService.synchronize.mockReturnValue(throwError(() => new Error('fail')));

    component.sync();
    await fixture.whenStable();
    fixture.detectChanges();

    const feedback = fixture.nativeElement.querySelector(
      '[data-testid="sync-feedback"]',
    ) as HTMLElement | null;
    expect(feedback).not.toBeNull();
    expect(feedback!.classList.contains('error')).toBe(true);
    expect(feedback!.textContent).toContain('La synchronisation n’a pas pu être confirmée.');
  });

  it('does not revoke a broker account when confirmation is cancelled', () => {
    vi.spyOn(window, 'confirm').mockReturnValue(false);

    component.revokeBrokerAccount(brokerAccount('account-1'));

    expect(brokerAccountService.revoke).not.toHaveBeenCalled();
    expect(component.revokingAccountId()).toBeNull();
  });

  it('revokes a confirmed broker account and reloads the list', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);

    component.revokeBrokerAccount(brokerAccount('account-1'));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(brokerAccountService.revoke).toHaveBeenCalledWith('account-1');
    expect(brokerAccountService.list).toHaveBeenCalledTimes(2);
    expect(component.revokingAccountId()).toBeNull();
    expect(component.revokeFeedback()).toEqual({
      kind: 'success',
      message: 'Le compte broker « Test account » a été révoqué.',
    });
  });

  it('shows safe feedback when broker-account revocation fails', async () => {
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    brokerAccountService.revoke.mockReturnValue(throwError(() => new Error('callback failed')));

    component.revokeBrokerAccount(brokerAccount('account-1'));
    await fixture.whenStable();
    fixture.detectChanges();

    expect(component.revokingAccountId()).toBeNull();
    expect(component.revokeFeedback()).toEqual({
      kind: 'error',
      message: 'La révocation n’a pas pu être confirmée. Vérifiez l’état du compte.',
    });
    expect(component.revokeFeedback()?.message).not.toContain('callback failed');
  });

  it('prevents concurrent broker-account revocations', () => {
    const pending = new Subject<void>();
    vi.spyOn(window, 'confirm').mockReturnValue(true);
    brokerAccountService.revoke.mockReturnValue(pending);
    const account = brokerAccount('account-1');

    component.revokeBrokerAccount(account);
    component.revokeBrokerAccount(account);

    expect(brokerAccountService.revoke).toHaveBeenCalledTimes(1);
    pending.next();
    pending.complete();
  });

  it('does not render a revoke action for an already revoked account', async () => {
    brokerAccountService.list.mockReturnValue(of([brokerAccount('account-1', 'REVOKED')]));
    fixture.destroy();
    fixture = TestBed.createComponent(Accounts);
    component = fixture.componentInstance;
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="revoke-broker-account-button"]'),
    ).toBeNull();
  });

  it('disables the sync button and shows progress label while syncing', async () => {
    accountService.synchronize.mockReturnValue(new Subject<string>());

    component.sync();
    await fixture.whenStable();
    fixture.detectChanges();

    const button = fixture.nativeElement.querySelector(
      '[data-testid="synchronize-button"]',
    ) as HTMLButtonElement;
    expect(button.disabled).toBe(true);
    expect(button.textContent).toContain('Synchronisation…');
  });

  it('does not claim that no broker account exists when a synchronized account is present', async () => {
    accounts.next([
      {
        accountId: 'account-1',
      } as Account,
    ]);

    fixture.detectChanges();
    await fixture.whenStable();

    expect(fixture.nativeElement.textContent).not.toContain('Aucun compte broker connecté.');
    expect(fixture.nativeElement.textContent).toContain(
      'Compte broker synchronisé via la configuration existante.',
    );
  });

  it('creates a PAPER account with initial capital without requesting credentials', async () => {
    component.riskProfileSelection.setValue('profile-1::1.0.0');
    component.brokerForm.setValue({
      provider: 'KRAKEN',
      executionMode: 'PAPER',
      displayName: 'Paper account',
      initialCapital: 10000,
      apiKey: '',
      apiSecret: '',
      passphrase: '',
    });

    component.connectBroker();
    await fixture.whenStable();

    expect(brokerAccountService.createPaper).toHaveBeenCalledWith({
      provider: 'KRAKEN',
      displayName: 'Paper account',
      initialCapital: 10000,
      riskProfile: { profileId: 'profile-1', semanticVersion: '1.0.0' },
    });
    expect(brokerAccountService.createAndConnect).not.toHaveBeenCalled();
    expect(component.connectionFeedback()?.kind).toBe('success');
  });

  function brokerAccount(
    id: string,
    connectionStatus: BrokerAccount['connectionStatus'] = 'CONNECTED',
  ): BrokerAccount {
    return {
      id,
      provider: 'KRAKEN',
      executionMode: 'LIVE',
      displayName: 'Test account',
      externalAccountId: null,
      connectionStatus,
      lastValidatedAt: null,
      lastSynchronizedAt: null,
      createdAt: '2026-07-29T10:00:00Z',
      updatedAt: '2026-07-29T10:00:00Z',
    };
  }

  it('requires explicit risk profile selection for PAPER accounts', () => {
    component.brokerForm.setValue({
      provider: 'KRAKEN',
      executionMode: 'PAPER',
      displayName: 'Paper account',
      initialCapital: 10000,
      apiKey: '',
      apiSecret: '',
      passphrase: '',
    });

    component.connectBroker();

    expect(brokerAccountService.createPaper).not.toHaveBeenCalled();
  });

  it('requires positive initial capital for a PAPER account', () => {
    component.brokerForm.setValue({
      provider: 'KRAKEN',
      executionMode: 'PAPER',
      displayName: 'Paper account',
      initialCapital: null,
      apiKey: '',
      apiSecret: '',
      passphrase: '',
    });

    component.connectBroker();

    expect(brokerAccountService.createPaper).not.toHaveBeenCalled();
  });

  it('explains the state of the automatic synchronization', () => {
    const status = (state: 'ACTIVE' | 'PAUSED' | 'DISABLED', reason: string | null) =>
      component.synchronizationLabel({
        brokerAccountId: 'ctrader-account-1',
        state,
        reason,
        lastSynchronizedAt: null,
        nextSynchronizationAt: null,
      });

    expect(status('ACTIVE', null)).toBe('Synchronisation automatique active.');
    expect(status('ACTIVE', 'LAST_ATTEMPT_FAILED')).toContain('a échoué');
    expect(status('PAUSED', 'AUTHORIZATION_REQUIRED')).toContain('Reconnectez le compte');
    expect(status('PAUSED', 'DAILY_LIMIT_REACHED')).toContain('Le bouton reste utilisable');
    expect(status('DISABLED', null)).toContain('désactivée');
  });

  it('shows the last synchronization and the reason of a pause under the account', async () => {
    accountService.getAccounts.mockReturnValue(
      of([{ accountId: 'account-1', brokerAccountId: 'ctrader-account-1', name: 'FTMO' }]),
    );
    accountService.automaticSynchronization.mockReturnValue(
      of([
        {
          brokerAccountId: 'ctrader-account-1',
          state: 'PAUSED',
          reason: 'AUTHORIZATION_REQUIRED',
          lastSynchronizedAt: '2026-12-28T10:00:00Z',
          nextSynchronizationAt: null,
        },
      ]),
    );
    brokerAccountService.list.mockReturnValue(
      of([brokerAccount('ctrader-account-1', 'CONNECTED')]),
    );

    const page = TestBed.createComponent(Accounts);
    await page.whenStable();
    await new Promise((resolve) => setTimeout(resolve, 10));
    page.detectChanges();

    const status = page.nativeElement.querySelector(
      '[data-testid="automatic-synchronization-status"]',
    );
    expect(status.textContent).toContain('Dernière synchronisation');
    expect(status.textContent).toContain('28/12/2026');
    expect(status.textContent).toContain('Synchronisation automatique en pause');
  });

  const CTRADER = '3d6c3f0a-8d2d-4f4d-9a4c-7a2e1b5c9012';

  async function show(brokers: BrokerAccount[], trading: Partial<Account>[]): Promise<void> {
    brokerAccounts.next(brokers);
    accounts.next(trading as Account[]);
    await settle();
  }

  async function settle(): Promise<void> {
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const panels = (): HTMLElement[] => [
    ...fixture.nativeElement.querySelectorAll('[data-testid="account-panel"]'),
  ];
  const within = (panel: HTMLElement, testId: string): HTMLElement | null =>
    panel.querySelector(`[data-testid="${testId}"]`);

  it('shows a linked account once and keeps the unlinked ones visible', async () => {
    await show(
      [brokerAccount('linked'), brokerAccount('alone')],
      [
        { accountId: 'a', brokerAccountId: 'linked', name: 'Linked' },
        { accountId: 'b', name: 'Without connection' },
        { accountId: 'c', brokerAccountId: 'revoked', name: 'Revoked connection' },
      ],
    );

    expect(panels()).toHaveLength(4);
    expect(within(panels()[0], 'provision-trading-account-button')).toBeNull();
    expect(within(panels()[1], 'provision-trading-account-button')).not.toBeNull();
    expect(panels()[2].textContent).toContain('Without connection');
    expect(panels()[3].textContent).toContain('Aucune connexion active');
  });

  it('keeps identifiers and internal codes in the technical section', async () => {
    const broker = brokerAccount('broker-1', 'REAUTHENTICATION_REQUIRED');
    broker.provider = CTRADER;
    await show(
      [broker],
      [
        {
          accountId: 'a',
          brokerAccountId: 'broker-1',
          baseCurrency: 'USD',
          equity: null,
          snapshotCompleteness: 'INCOMPLETE',
          synchronizationReasons: ['EQUITY_UNAVAILABLE'],
        },
      ],
    );

    const technical = panels()[0].querySelector('details')!;
    expect(technical.open).toBe(false);
    expect(technical.textContent).toContain(CTRADER);
    expect(technical.textContent).toContain('EQUITY_UNAVAILABLE');
    technical.remove();
    expect(panels()[0].textContent).toContain('cTrader');
    expect(panels()[0].textContent).not.toContain(CTRADER);
    expect(panels()[0].textContent).not.toMatch(/[A-Z]+_[A-Z]+/);
  });

  it('leads with the restore action and its reason when the connection is lost', async () => {
    await show(
      [brokerAccount('lost', 'INVALID_CREDENTIALS'), brokerAccount('fine')],
      [
        { accountId: 'a', brokerAccountId: 'lost' },
        { accountId: 'b', brokerAccountId: 'fine' },
      ],
    );

    const header = (panel: HTMLElement) => panel.querySelector<HTMLElement>('.panel-header')!;
    expect(header(panels()[0]).textContent).toContain('Rétablir la connexion');
    expect(within(panels()[0], 'connection-reason')!.textContent).toContain('refusé');
    expect(within(panels()[0], 'operational-synchronize-button')).not.toBeNull();
    expect(within(header(panels()[1]), 'operational-synchronize-button')).not.toBeNull();
    expect(within(panels()[1], 'recover-broker-account-button')).not.toBeNull();
    expect(within(panels()[1], 'connection-reason')).toBeNull();
  });

  it('opens the restore form and shows its result in the panel of the account', async () => {
    await show([brokerAccount('first'), brokerAccount('lost', 'DISCONNECTED')], []);
    within(panels()[1], 'recover-broker-account-button')!.click();
    await settle();

    expect(within(panels()[1], 'connection-form')).not.toBeNull();
    expect(fixture.nativeElement.querySelectorAll('[data-testid="connection-form"]')).toHaveLength(
      1,
    );

    component.brokerForm.patchValue({ apiKey: 'a'.repeat(8), apiSecret: 'b'.repeat(16) });
    component.connectBroker();
    await settle();
    expect(within(panels()[1], 'connection-feedback')).not.toBeNull();
    expect(within(panels()[0], 'connection-feedback')).toBeNull();
  });

  it('opens the form to add an account on demand once an account exists', async () => {
    const form = () => fixture.nativeElement.querySelector('[data-testid="connection-form"]');
    expect(form()).not.toBeNull();
    await show([brokerAccount('first')], []);
    expect(form()).toBeNull();

    fixture.nativeElement.querySelector('[data-testid="add-account-button"]').click();
    await settle();
    expect(form()).not.toBeNull();

    fixture.nativeElement.querySelector('[data-testid="close-account-form-button"]').click();
    await settle();
    expect(form()).toBeNull();
  });

  it('replaces the message of an earlier action on another account', async () => {
    await show(
      [brokerAccount('first'), brokerAccount('second')],
      [
        { accountId: 'a', brokerAccountId: 'first' },
        { accountId: 'b', brokerAccountId: 'second' },
      ],
    );
    within(panels()[0], 'operational-synchronize-button')!.click();
    await settle();
    expect(within(panels()[0], 'sync-feedback')!.textContent).toContain('il manque des données');

    vi.spyOn(window, 'confirm').mockReturnValue(true);
    within(panels()[1], 'disconnect-broker-account-button')!.click();
    await settle();
    expect(within(panels()[1], 'disconnect-feedback')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('[data-testid="sync-feedback"]')).toBeNull();
  });

  it('keeps the technical section open while the accounts are read again', async () => {
    await show([brokerAccount('first')], [{ accountId: 'a', brokerAccountId: 'first' }]);
    const technical = panels()[0].querySelector('details')!;
    technical.open = true;
    accountService.getAccounts.mockReturnValue(
      of([{ accountId: 'a', brokerAccountId: 'first', name: 'Read again' }]),
    );
    within(panels()[0], 'operational-synchronize-button')!.click();
    await settle();

    expect(panels()[0].querySelector('details')).toBe(technical);
    expect(technical.open).toBe(true);
  });

  it('offers the Kraken synchronization only where it can apply', async () => {
    const button = () => fixture.nativeElement.querySelector('[data-testid="synchronize-button"]');
    const cTrader = { ...brokerAccount('ctrader'), provider: CTRADER };
    await show([cTrader], []);
    expect(button()).toBeNull();
    await show([cTrader, brokerAccount('kraken')], []);
    expect(button()).not.toBeNull();
  });

  it('says that the accounts could not be read instead of saying that there is none', async () => {
    brokerAccounts.error(new Error('down'));
    await settle();

    expect(fixture.nativeElement.querySelector('[data-testid="accounts-error"]')).not.toBeNull();
    expect(fixture.nativeElement.querySelector('[data-testid="no-account"]')).toBeNull();
  });
});
