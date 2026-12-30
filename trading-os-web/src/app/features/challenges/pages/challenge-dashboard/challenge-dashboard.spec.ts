import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { BehaviorSubject, delay, of, throwError } from 'rxjs';
import { vi } from 'vitest';
import { Account } from '../../../../core/models/account.model';
import {
  ChallengeDefinition,
  ChallengeInstance,
  ChallengeProgress,
} from '../../../../core/models/challenge.model';
import { AccountService } from '../../../../core/services/account.service';
import { ChallengeService } from '../../../../core/services/challenge.service';
import { ChallengeDashboard } from './challenge-dashboard';

describe('ChallengeDashboard', () => {
  let fixture: ComponentFixture<ChallengeDashboard>;
  let challengeService: {
    findCatalog: ReturnType<typeof vi.fn>;
    startChallenge: ReturnType<typeof vi.fn>;
    endChallenge: ReturnType<typeof vi.fn>;
    findProgress: ReturnType<typeof vi.fn>;
  };
  let accounts: BehaviorSubject<Account[]>;

  const accountOne = account('account-1', 'Primary');
  const accountTwo = account('account-2', 'Secondary');
  const definition = challengeDefinition();

  beforeEach(async () => {
    accounts = new BehaviorSubject<Account[]>([accountOne, accountTwo]);
    challengeService = {
      findCatalog: vi.fn(() => of([definition])),
      startChallenge: vi.fn(() => of(challengeInstance('account-1', 'ACTIVE'))),
      endChallenge: vi.fn(() => of(challengeInstance('account-1', 'ENDED'))),
      findProgress: vi.fn(() => of(progress('account-1', 'ACTIVE'))),
    };
    await configure({ getAccounts: () => accounts });
  });

  it('renders the active backend projection and account selector', async () => {
    await create();

    expect(text()).toContain('ACTIVE');
    expect(text()).toContain('KRAKEN_PROP');
    expect(text()).toContain('52,000');
    expect(text()).toContain('Progression vers l’objectif');
    expect(fixture.nativeElement.querySelector('select')).not.toBeNull();
  });

  it('renders the definition referenced by the active backend Challenge', async () => {
    const ftmo = ftmoDefinition();
    challengeService.findCatalog.mockReturnValue(of([definition, ftmo]));
    challengeService.findProgress.mockReturnValue(
      of(progress('account-1', 'ACTIVE', ftmo.id, ftmo.definitionVersion)),
    );

    await create();

    expect(text()).toContain('2-Step · STANDARD');
    expect(text()).toContain('FTMO');
    expect(text()).not.toContain('KRAKEN_PROP');
  });

  it('renders the no-Challenge state only for the explicit backend code', async () => {
    challengeService.findProgress.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 404,
            error: { code: 'CHALLENGE_NOT_STARTED' },
          }),
      ),
    );
    await create();

    expect(text()).toContain('Aucun Challenge démarré');
    expect(text()).toContain('ADVANCED');
  });

  it('keeps generic progress failures out of the no-Challenge state', async () => {
    challengeService.findProgress.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 500,
            error: { detail: 'Challenge configuration is unavailable' },
          }),
      ),
    );
    await create();

    expect(text()).toContain('État Challenge indisponible');
    expect(text()).not.toContain('Aucun Challenge démarré');
  });

  it('stops polling after the explicit no-Challenge response', async () => {
    vi.useFakeTimers();
    try {
      challengeService.findProgress.mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 404,
              error: { code: 'CHALLENGE_NOT_STARTED' },
            }),
        ),
      );
      fixture = TestBed.createComponent(ChallengeDashboard);
      fixture.detectChanges();
      await vi.advanceTimersByTimeAsync(0);
      fixture.detectChanges();
      await vi.advanceTimersByTimeAsync(5_000);

      expect(challengeService.findProgress).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });

  it('waits for a slow answer before asking again', async () => {
    vi.useFakeTimers();
    try {
      challengeService.findProgress.mockReturnValue(
        of(progress('account-1', 'ACTIVE')).pipe(delay(12_000)),
      );
      fixture = TestBed.createComponent(ChallengeDashboard);
      fixture.detectChanges();
      await vi.advanceTimersByTimeAsync(12_000);
      fixture.detectChanges();
      expect(text()).toContain('ACTIVE');
      expect(challengeService.findProgress).toHaveBeenCalledTimes(1);

      await vi.advanceTimersByTimeAsync(5_000);
      expect(challengeService.findProgress).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it('starts the selected definition for the selected account', async () => {
    await create();

    fixture.componentInstance.startSelectedChallenge();
    await nextTask();
    fixture.detectChanges();

    expect(challengeService.startChallenge).toHaveBeenCalledWith('account-1', {
      definitionId: definition.id,
      definitionVersion: definition.definitionVersion,
    });
    expect(text()).toContain('Challenge démarré');
  });

  it('renders a rejected start without hiding the error', async () => {
    challengeService.findProgress.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 404,
            error: { code: 'CHALLENGE_NOT_STARTED' },
          }),
      ),
    );
    challengeService.startChallenge.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'ACTIVE_CHALLENGE_EXISTS',
              detail: 'Ce compte a déjà un challenge en cours.',
              nextStep: 'ACT_FIRST',
            },
          }),
      ),
    );
    await create();

    fixture.componentInstance.startSelectedChallenge();
    await nextTask();
    fixture.detectChanges();

    expect(text()).toContain('Ce compte a déjà un challenge en cours.');
  });

  it('renders PASSED and BREACHED as terminal states', async () => {
    challengeService.findProgress.mockReturnValue(of(progress('account-1', 'PASSED')));
    await create();
    expect(text()).toContain('Challenge réussi');
    expect(text()).toContain('Target reached');
    expect(text()).toContain('terminal-risk-evaluation');

    challengeService.findProgress.mockReturnValue(of(progress('account-1', 'BREACHED')));
    await reconfigure({ getAccounts: () => accounts });
    expect(text()).toContain('Challenge breached');
  });

  it('asks for the provider start date and sends it', async () => {
    challengeService.findCatalog.mockReturnValue(of([freeTrialDefinition()]));
    challengeService.findProgress.mockReturnValue(
      throwError(
        () => new HttpErrorResponse({ status: 404, error: { code: 'CHALLENGE_NOT_STARTED' } }),
      ),
    );
    await create();

    expect(text()).toContain('Essai gratuit 2-Step · STANDARD');
    expect(text()).toContain('14 jours');
    expect(text()).toContain('Date de début affichée par FTMO');
    const button = fixture.nativeElement.querySelector('.primary-action') as HTMLButtonElement;
    expect(button.disabled).toBe(true);
    fixture.componentInstance.startSelectedChallenge();
    expect(challengeService.startChallenge).not.toHaveBeenCalled();

    input('input[type="date"]', '2026-12-29');
    expect(button.disabled).toBe(false);
    button.click();

    expect(challengeService.startChallenge).toHaveBeenCalledWith('account-1', {
      definitionId: 'definition-trial',
      definitionVersion: '1.0.0',
      evaluationStartedOn: '2026-12-29',
    });
  });

  it('shows the equity levels, the trading days, the remaining days and the reference', async () => {
    challengeService.findCatalog.mockReturnValue(of([freeTrialDefinition()]));
    challengeService.findProgress.mockReturnValue(of(brokerProgress('ACTIVE')));
    await create();

    expect(text()).toContain('$97,000.00');
    expect(text()).toContain('$90,000.00');
    expect(text()).toMatch(/1\s+sur 2/);
    expect(text()).toContain('13 jours restants');
    expect(text()).toMatch(/L’espace client\s+FTMO reste la référence/);
    expect(text()).not.toContain('plus de 35 minutes');
  });

  it('marks an old account reading and never shows an unknown fact as zero', async () => {
    const old = brokerProgress('ACTIVE');
    challengeService.findProgress.mockReturnValue(
      of({
        ...old,
        dailyLossRemaining: null,
        followUp: {
          ...old.followUp!,
          dailyEquityFloor: null,
          tradingDays: null,
          accountReadingOld: true,
        },
      }),
    );
    await create();

    expect(text()).toContain('plus de 35 minutes');
    expect(text()).toContain('Indisponible');
    expect(text()).not.toContain('à ne pas franchir aujourd’hui');
    expect(text()).toContain('après une prochaine lecture du compte');
  });

  it('says that the equity is estimated and warns when the estimate reaches a limit', async () => {
    const open = brokerProgress('ACTIVE');
    challengeService.findCatalog.mockReturnValue(of([freeTrialDefinition()]));
    challengeService.findProgress.mockReturnValue(
      of({ ...open, followUp: { ...open.followUp!, estimatedEquity: 99550.25 } }),
    );
    await create();
    expect(text()).toMatch(/Équité estimée :\s+\$99,550.25/);
    expect(text()).not.toContain('une limite est atteinte');

    challengeService.findProgress.mockReturnValue(
      of({
        ...open,
        dailyLossRemaining: 0,
        followUp: { ...open.followUp!, estimatedEquity: 96000 },
      }),
    );
    await reconfigure({ getAccounts: () => accounts });
    expect(text()).toContain('une limite est atteinte');
  });

  it('says when the margins are older than the last account reading', async () => {
    const late = brokerProgress('ACTIVE');
    challengeService.findProgress.mockReturnValue(
      of({ ...late, followUp: { ...late.followUp!, marginsOutdated: true } }),
    );
    await create();

    expect(text()).toContain('Les marges n’ont pas pu être recalculées');
  });

  it('stops the follow-up with a reason, then offers another start', async () => {
    challengeService.findProgress.mockReturnValue(of(brokerProgress('ACTIVE')));
    await create();
    const button = fixture.nativeElement.querySelector('.secondary-action') as HTMLButtonElement;
    expect(button.disabled).toBe(true);

    input('.follow-up input', 'Mauvaise date');
    challengeService.findProgress.mockReturnValue(of(brokerProgress('ENDED')));
    button.click();
    await nextTask();
    fixture.detectChanges();

    expect(challengeService.endChallenge).toHaveBeenCalledWith('account-1', 'Mauvaise date');
    expect(text()).toContain('Suivi terminé sans résultat');
    expect(text()).toContain('Nouveau suivi');
  });

  it('updates progress when the account changes', async () => {
    await create();

    fixture.componentInstance.selectAccount('account-2');
    await nextTask();
    fixture.detectChanges();

    expect(challengeService.findProgress).toHaveBeenCalledWith('account-2');
  });

  it('shows an actionable empty account state', async () => {
    await reconfigure({ getAccounts: () => of([]) });

    expect(text()).toContain('Aucun compte disponible');
    expect(text()).toContain('Ouvrir Accounts');
  });

  async function configure(accountProvider: { getAccounts: () => unknown }): Promise<void> {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ChallengeDashboard],
      providers: [
        provideRouter([]),
        { provide: AccountService, useValue: accountProvider },
        { provide: ChallengeService, useValue: challengeService },
      ],
    }).compileComponents();
  }

  async function reconfigure(accountProvider: { getAccounts: () => unknown }): Promise<void> {
    await configure(accountProvider);
    await create();
  }

  async function create(): Promise<void> {
    fixture = TestBed.createComponent(ChallengeDashboard);
    fixture.detectChanges();
    await nextTask();
    fixture.detectChanges();
  }

  function nextTask(): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, 0));
  }

  function input(selector: string, value: string): void {
    const element = fixture.nativeElement.querySelector(selector) as HTMLInputElement;
    element.value = value;
    element.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function freeTrialDefinition(): ChallengeDefinition {
    return {
      ...definition,
      id: 'definition-trial',
      provider: 'FTMO',
      product: 'FREE_TRIAL_2_STEP',
      planCode: 'STANDARD',
      startingCapital: 100000,
      profitTargetRatio: 0.05,
      durationDays: 14,
      evaluationStartRequired: true,
    };
  }

  function brokerProgress(status: ChallengeProgress['status']): ChallengeProgress {
    return {
      ...progress('account-1', status, 'definition-trial', '1.0.0'),
      dailyLossRemaining: 1000,
      totalDrawdownRemaining: 8000,
      followUp: {
        phaseKey: 'FREE_TRIAL',
        dailyEquityFloor: 97000,
        totalEquityFloor: 90000,
        tradingDays: 1,
        minimumTradingDays: 2,
        evaluationStartedOn: '2026-12-29',
        endsOn: '2027-01-12',
        daysRemaining: 13,
        endedAt: status === 'ENDED' ? '2026-12-30T13:00:00Z' : null,
        brokerAccount: true,
        accountReadAt: '2026-12-30T12:55:00Z',
        accountReadingOld: false,
      },
    };
  }

  function text(): string {
    return fixture.nativeElement.textContent;
  }

  function account(accountId: string, name: string): Account {
    return {
      accountId,
      name,
      baseCurrency: 'USD',
      balances: { balances: { USD: 50000 } },
      equity: 50000,
      peakEquity: 50000,
      rulesId: 'rules-1',
      userId: 'user-1',
    };
  }

  function challengeDefinition(): ChallengeDefinition {
    return {
      id: 'definition-1',
      definitionVersion: '1.0.0',
      provider: 'KRAKEN_PROP',
      product: 'EVALUATION',
      planCode: 'ADVANCED',
      capitalCurrency: 'USD',
      startingCapital: 50000,
      profitTargetRatio: 0.09,
      progressionValueSource: 'EQUITY',
      requiredSettlementModel: 'CASH',
      requiredInstrumentProductType: 'LINEAR_PERPETUAL',
      riskPolicyId: 'policy-1',
      riskPolicyVersion: '1.0.0',
      sourceUrl: 'https://example.test',
      retrievedAt: '2026-10-13T12:00:00Z',
      effectiveFrom: '2026-10-13T12:00:00Z',
      provenance: 'test',
    };
  }

  function progress(
    accountId: string,
    status: ChallengeProgress['status'],
    definitionId = definition.id,
    definitionVersion = definition.definitionVersion,
  ): ChallengeProgress {
    return {
      challengeId: `challenge-${accountId}`,
      accountId,
      definitionId,
      definitionVersion,
      status,
      startingCapital: 50000,
      currentValue: 52000,
      targetValue: 54500,
      currentProfit: 2000,
      targetProgress: 0.4444,
      dailyReferenceBalance: null,
      dailyLossRemaining: null,
      totalDrawdownRemaining: null,
      evaluatedAt: '2026-10-13T12:00:00Z',
      passedAt: status === 'PASSED' ? '2026-10-14T12:00:00Z' : null,
      breachedAt: status === 'BREACHED' ? '2026-10-14T12:00:00Z' : null,
      terminalReason:
        status === 'ACTIVE' ? null : status === 'PASSED' ? 'Target reached' : 'Daily loss limit',
      terminalRiskEvaluationId: status === 'ACTIVE' ? null : 'terminal-risk-evaluation',
    };
  }

  function ftmoDefinition(): ChallengeDefinition {
    return {
      ...definition,
      id: 'definition-ftmo',
      provider: 'FTMO',
      product: '2_STEP',
      planCode: 'STANDARD',
      profitTargetRatio: 0.1,
    };
  }

  function challengeInstance(
    accountId: string,
    status: ChallengeInstance['status'],
  ): ChallengeInstance {
    return {
      id: 'challenge-1',
      accountId,
      definitionId: definition.id,
      definitionVersion: definition.definitionVersion,
      riskPolicyId: definition.riskPolicyId,
      riskPolicyVersion: definition.riskPolicyVersion,
      startingCapital: definition.startingCapital,
      capitalCurrency: definition.capitalCurrency,
      startedAt: '2026-10-13T12:00:00Z',
      status,
      passedAt: null,
      breachedAt: null,
      terminalReason: null,
      terminalRiskEvaluationId: null,
    };
  }
});
