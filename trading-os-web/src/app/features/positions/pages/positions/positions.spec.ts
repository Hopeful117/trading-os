import { ComponentFixture, TestBed } from '@angular/core/testing';
import { HttpErrorResponse } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { ActivatedRoute } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { vi } from 'vitest';
import {
  Account,
  AutomaticSynchronizationStatus,
  PendingReading,
} from '../../../../core/models/account.model';
import { OpenPositionDashboardView } from '../../../../core/models/dashboard-summary.model';
import { AccountService } from '../../../../core/services/account.service';
import { PositionService } from '../../../../core/services/position.service';
import { Positions } from './positions';

describe('Positions', () => {
  let fixture: ComponentFixture<Positions>;
  let positionService: {
    getPositions: ReturnType<typeof vi.fn>;
    getClosedTrades: ReturnType<typeof vi.fn>;
    closePosition: ReturnType<typeof vi.fn>;
    reconcileClose: ReturnType<typeof vi.fn>;
    getUnfinishedCloses: ReturnType<typeof vi.fn>;
  };

  const synchronization: Omit<AutomaticSynchronizationStatus, 'brokerAccountId'> = {
    state: 'ACTIVE',
    reason: null,
    lastSynchronizedAt: null,
    nextSynchronizationAt: null,
  };

  const accounts: Account[] = [
    {
      accountId: 'account-1',
      name: 'Primary',
      baseCurrency: 'USD',
      balances: { balances: { USD: 1000 } },
      equity: 1000,
      peakEquity: 1100,
      rulesId: 'rules-1',
      userId: 'user-1',
    },
    {
      accountId: 'account-2',
      name: 'Secondary',
      baseCurrency: 'USD',
      balances: { balances: { USD: 500 } },
      equity: 500,
      peakEquity: 600,
      rulesId: 'rules-2',
      userId: 'user-1',
    },
  ];

  const positions: OpenPositionDashboardView[] = [
    makePosition('p1', 'BTC/USD', 'BUY', 100),
    makePosition('p2', 'ETH/USD', 'SELL', -50),
  ];

  beforeEach(async () => {
    positionService = {
      getPositions: vi.fn(() => of({ positions, observedAt: null })),
      getClosedTrades: vi.fn(() => of([])),
      closePosition: vi.fn(() => of({})),
      reconcileClose: vi.fn(() => of({})),
      getUnfinishedCloses: vi.fn(() => of([])),
    };
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService);
  });

  it('displays positions when data available', async () => {
    await create();
    expect(text()).toContain('BTC/USD');
    expect(text()).toContain('ETH/USD');
    expect(text()).toContain('2 position(s) ouverte(s)');
  });

  it('preserves both account and position identity in the intelligence link', async () => {
    await create();

    const links = fixture.nativeElement.querySelectorAll(
      '[data-testid="position-intelligence-link"]',
    ) as NodeListOf<HTMLAnchorElement>;

    expect(links[0].getAttribute('href')).toContain(
      '/positions/intelligence?accountId=account-1&positionId=p1',
    );
  });

  describe('while a reading of the account is awaited', () => {
    const soon = () => new Date(Date.now() + 90_000).toISOString();

    async function createWithPending(pendingReading: PendingReading) {
      TestBed.resetTestingModule();
      await configureTestingModule(
        {
          getAccounts: () => of([{ ...accounts[0], brokerAccountId: 'broker-1' }]),
          automaticSynchronization: () =>
            of([
              { ...synchronization, brokerAccountId: 'broker-1', pendingReading },
              { ...synchronization, brokerAccountId: 'other', pendingReading: null },
            ]),
        },
        positionService,
      );
      await create();
      return fixture.nativeElement.querySelector('[data-testid="pending-reading"]')?.textContent;
    }

    it('says that a position is missing after an order, and when it will be read', async () => {
      positionService.getPositions.mockReturnValue(of({ positions: [], observedAt: null }));
      const notice = await createWithPending({
        cause: 'ORDER',
        acceptedAt: '2026-12-29T20:50:57Z',
        expectedAt: soon(),
      });
      expect(notice).toContain("n'apparaît pas encore ici");
      expect(notice).toContain('Trading OS relira le compte vers');
    });

    it('says what to do when no reading is planned', async () => {
      const notice = await createWithPending({
        cause: 'CLOSE',
        acceptedAt: '2026-12-29T20:53:35Z',
        expectedAt: null,
      });
      expect(notice).toContain('La position reste');
      expect(notice).toContain('synchronisez le compte');
    });

    it('says that a late reading is about to run', async () => {
      const notice = await createWithPending({
        cause: 'ORDER',
        acceptedAt: '2026-12-29T20:50:57Z',
        expectedAt: '2026-12-29T20:53:00Z',
      });
      expect(notice).toContain('va avoir lieu');
    });
  });

  it('reads the closed trades again as soon as a position disappears', async () => {
    vi.useFakeTimers();
    try {
      fixture = TestBed.createComponent(Positions);
      fixture.detectChanges();
      await vi.advanceTimersByTimeAsync(10_000);
      expect(positionService.getClosedTrades).toHaveBeenCalledTimes(1);

      positionService.getPositions.mockReturnValue(
        of({ positions: [positions[1]], observedAt: null }),
      );
      await vi.advanceTimersByTimeAsync(10_000);
      expect(positionService.getClosedTrades).toHaveBeenCalledTimes(2);
    } finally {
      fixture.destroy();
      vi.useRealTimers();
    }
  });

  it('replaces the close button of a cTrader position whose close is accepted', async () => {
    positionService.getPositions.mockReturnValue(
      of({ positions: [{ ...positions[0], provider: 'CTRADER' }], observedAt: null }),
    );
    await create();
    expect(fixture.nativeElement.querySelector('.btn-close-exposure')).not.toBeNull();

    fixture.componentInstance.getCloseState('p1', 'account-1').status = 'ACKNOWLEDGED';
    fixture.componentInstance.selectAccount('account-1');
    await nextTask();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('.btn-close-exposure')).toBeNull();
    expect(text()).toContain('Fermeture acceptée par cTrader');
  });

  it('displays empty state when no positions', async () => {
    positionService.getPositions.mockReturnValue(of({ positions: [], observedAt: null }));
    await create();
    expect(text()).toContain('Aucune position ouverte.');
  });

  it('displays loading state during initial fetch', async () => {
    positionService.getPositions.mockReturnValue(new Observable(() => {}));
    await create();
    expect(text()).toContain('Chargement des positions…');
  });

  it('displays error state when retrieval fails', async () => {
    positionService.getPositions.mockReturnValue(throwError(() => new Error('unavailable')));
    await create();
    expect(text()).toContain('données des positions sont temporairement indisponibles');
  });

  it('preserves last known state on refresh failure', async () => {
    await create();
    expect(text()).toContain('BTC/USD');

    fixture.componentInstance.selectAccount('account-2');
    await nextTask();
    fixture.detectChanges();

    positionService.getPositions.mockReturnValue(throwError(() => new Error('refresh failed')));
    fixture.componentInstance.selectAccount('account-1');
    await nextTask();
    await nextTask();
    fixture.detectChanges();

    expect(text()).toContain('BTC/USD');
    expect(text()).toContain('données des positions sont temporairement indisponibles');
  });

  it('lists closed trades even when no position is open', async () => {
    positionService.getPositions.mockReturnValue(of({ positions: [], observedAt: null }));
    positionService.getClosedTrades.mockReturnValue(
      of([
        {
          tradeId: 't1',
          symbol: 'EUR/USD',
          side: 'SELL',
          quantity: 1000,
          entryPrice: 1.06971,
          exitPrice: 1.06991,
          grossPnl: -0.2,
          currency: 'USD',
          openedAt: '2026-12-27T23:28:13Z',
          closedAt: '2026-12-27T23:54:24Z',
        },
      ]),
    );
    await create();

    const closed = fixture.nativeElement.querySelector('[data-testid="closed-trades"]');
    expect(positionService.getClosedTrades).toHaveBeenCalledWith('account-1');
    expect(closed.textContent).toContain('EUR/USD');
    expect(closed.textContent).toContain('-$0.20');
    expect(closed.textContent).toContain('hors frais');
  });

  it('distinguishes loading, empty and unavailable closed trades', async () => {
    await create();
    expect(text()).toContain('Aucun trade fermé sur ce compte.');

    positionService.getClosedTrades.mockReturnValue(new Observable(() => {}));
    await create();
    expect(text()).toContain('Chargement des trades fermés…');

    positionService.getClosedTrades.mockReturnValue(throwError(() => new Error('down')));
    await create();
    expect(text()).toContain('Les trades fermés sont temporairement indisponibles.');
  });

  it('shows Long/Short labels correctly', async () => {
    await create();
    expect(text()).toContain('Long');
    expect(text()).toContain('Short');
  });

  it('explains that an unidentified market blocks the risk calculation', async () => {
    positionService.getPositions.mockReturnValue(
      of({
        positions: [{ ...positions[0], provider: 'CTRADER', contractIssue: 'MARKET_UNKNOWN' }],
        observedAt: null,
      }),
    );
    await create();

    const notice = fixture.nativeElement.querySelector('[data-testid="position-contract-issue"]');
    expect(notice.textContent).toContain('absent du catalogue');
    expect(notice.textContent).toContain('risque est refusé');
  });

  it('displays protection status', async () => {
    await create();
    expect(text()).toContain('Stop loss manquant');
  });

  it('closes a cTrader position only after a confirmation of the facts known by Trading OS', async () => {
    positionService.getPositions.mockReturnValue(
      of({
        positions: [
          {
            ...positions[0],
            symbol: 'EUR/USD',
            stopLoss: 1.17432,
            provider: 'CTRADER',
            observedAt: '2026-12-27T22:20:00Z',
          },
        ],
        observedAt: null,
      }),
    );
    await create();

    expect(text()).toContain('1.17432');
    expect(text()).toContain('Non connu, à vérifier dans cTrader');
    expect(
      fixture.nativeElement.querySelector('[data-testid="position-observed-at"]').textContent,
    ).toContain('12/27/26');
    expect(
      fixture.nativeElement.querySelector('[data-testid="ctrader-close-notice"]').textContent,
    ).toContain('dernière synchronisation');

    fixture.nativeElement.querySelector('.btn-close-exposure').click();
    fixture.detectChanges();
    const facts = fixture.nativeElement.querySelector('[data-testid="ctrader-close-facts"]');
    expect(facts.textContent).toContain('Primary');
    expect(facts.textContent).toContain('EUR/USD');
    expect(facts.textContent).toContain('Long');
    expect(facts.textContent).toContain('1 unités');
    expect(facts.textContent).toContain('$100.00');
    expect(text()).not.toContain('Kraken');
    expect(positionService.closePosition).not.toHaveBeenCalled();

    fixture.nativeElement.querySelector('.btn-confirm').click();
    expect(positionService.closePosition).toHaveBeenCalledTimes(1);
    expect(positionService.closePosition.mock.calls[0].slice(0, 2)).toEqual(['account-1', 'p1']);
  });

  it('keeps the FIFO rule in the confirmation of a Kraken position', async () => {
    await create();
    fixture.nativeElement.querySelector('.btn-close-exposure').click();
    fixture.detectChanges();

    expect(text()).toContain('FIFO');
    expect(fixture.nativeElement.querySelector('[data-testid="ctrader-close-facts"]')).toBeNull();
  });

  describe('a close left unfinished before the page was opened', () => {
    const unfinished = (status: string, ageMs: number) => ({
      commandId: 'cmd-old',
      status,
      externalOrderId: null,
      failureReason: null,
      resolvedMutationScope: 'scope',
      reconciliationResult: null,
      brokerPositionReference: 'p1',
      requestedAt: new Date(Date.now() - ageMs).toISOString(),
    });
    const checkButton = () =>
      fixture.nativeElement.querySelector('[data-testid="close-result-reconcile-button"]');
    const closeButton = () => fixture.nativeElement.querySelector('.btn-close-exposure');

    it('is shown, blocks a new close, and can be checked', async () => {
      positionService.getUnfinishedCloses.mockReturnValue(of([unfinished('UNKNOWN', 0)]));
      positionService.reconcileClose.mockReturnValue(of(unfinished('NOT_EXECUTED', 0)));
      await create();

      expect(text()).toContain('Incertain');
      expect(closeButton().disabled).toBe(true);

      positionService.getUnfinishedCloses.mockReturnValue(of([]));
      checkButton().click();
      await nextTask();
      fixture.detectChanges();

      expect(positionService.reconcileClose).toHaveBeenCalledWith('account-1', 'cmd-old');
      expect(text()).toContain('Non exécutée');
      expect(closeButton().disabled).toBe(false);
    });

    it('is shown when the position is no longer in the list', async () => {
      positionService.getPositions.mockReturnValue(of({ positions: [], observedAt: null }));
      positionService.getUnfinishedCloses.mockReturnValue(of([unfinished('ACKNOWLEDGED', 0)]));
      await create();

      expect(text()).toContain('Acceptée');
      expect(checkButton()).not.toBeNull();
    });

    it('can be checked after an interruption, but not while its call may still run', async () => {
      positionService.getUnfinishedCloses.mockReturnValue(of([unfinished('SUBMITTED', 60_000)]));
      await create();
      expect(checkButton()).toBeNull();

      positionService.getUnfinishedCloses.mockReturnValue(of([unfinished('SUBMITTED', 121_000)]));
      await create();
      expect(checkButton()).not.toBeNull();
    });

    it('disappears when it ended elsewhere', async () => {
      positionService.getUnfinishedCloses.mockReturnValue(of([unfinished('UNKNOWN', 0)]));
      await create();
      positionService.getUnfinishedCloses.mockReturnValue(of([]));
      fixture.componentInstance.selectAccount('account-1');
      await nextTask();
      fixture.detectChanges();

      expect(text()).not.toContain('Incertain');
    });

    it('is announced as missing when it cannot be read', async () => {
      positionService.getUnfinishedCloses.mockReturnValue(throwError(() => new Error('down')));
      await create();

      expect(
        fixture.nativeElement.querySelector('[data-testid="closes-unavailable"]'),
      ).not.toBeNull();
      expect(text()).toContain('BTC/USD');
    });
  });

  describe('last synchronization without a position, too old to prove that none is open now', () => {
    const observed = (observedAt: Date, late: boolean) =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 503,
            error: {
              code: 'POSITION_SNAPSHOT_TOO_OLD',
              detail: 'La synchronisation automatique du compte est arrêtée ou en retard.',
              nextStep: late ? 'ACT_FIRST' : 'RETRY_LATER',
              observedAt: observedAt.toISOString(),
              late,
            },
          }),
      );
    const panel = () =>
      fixture.nativeElement.querySelector('[data-testid="last-empty-snapshot"]') as HTMLElement;

    it('gives the time of a recent synchronization too', async () => {
      const read = new Date(2026, 0, 5, 9, 7).toISOString();
      positionService.getPositions.mockReturnValue(of({ positions: [], observedAt: read }));
      await create();

      expect(panel().textContent).toContain('09:07 le 05/01/2026');
      expect(panel().textContent).toContain('vérifiez dans cTrader');
    });

    it('gives the time of the synchronization with open positions', async () => {
      const read = new Date(2026, 0, 5, 9, 7).toISOString();
      positionService.getPositions.mockReturnValue(of({ positions, observedAt: read }));
      await create();

      expect(text()).toContain('Compte lu à 09:07 le 05/01/2026');
    });

    it('gives the time of the synchronization and asks to check in cTrader', async () => {
      const now = new Date();
      positionService.getPositions.mockReturnValue(observed(now, false));
      await create();

      const time = [now.getHours(), now.getMinutes()].map((n) => String(n).padStart(2, '0'));
      expect(panel().textContent).toContain(`Aucune position ouverte à ${time.join(':')},`);
      expect(panel().textContent).toContain('vérifiez dans cTrader');
      expect(panel().textContent).not.toContain('retard');
      expect(panel().classList).toContain('empty');
      expect(text()).not.toContain('temporairement indisponibles');
    });

    it('warns with the date when the automatic synchronization is late', async () => {
      positionService.getPositions.mockReturnValue(observed(new Date(2026, 0, 5, 9, 7), true));
      await create();

      expect(panel().textContent).toContain('09:07 le 05/01/2026');
      expect(panel().textContent).toContain('en retard');
      expect(panel().classList).toContain('warning');
    });
  });

  it('says that an account is linked to no broker account', async () => {
    const detail = 'Ce compte n’est relié à aucun compte broker.';
    positionService.getPositions.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { code: 'ACCOUNT_NOT_LINKED', detail, nextStep: 'ACT_FIRST' },
          }),
      ),
    );
    await create();

    expect(text()).toContain(detail);
    expect(text()).not.toContain('temporairement');
  });

  it('displays PnL with correct classes', async () => {
    await create();
    expect(fixture.nativeElement.querySelectorAll('.pnl-main.positive')).toHaveLength(1);
    expect(fixture.nativeElement.querySelectorAll('.pnl-main.negative')).toHaveLength(1);
  });

  it('shows empty state when no accounts exist', async () => {
    await reconfigure({ getAccounts: () => of([]) }, positionService);
    expect(text()).toContain('Aucun compte');
    expect(positionService.getPositions).not.toHaveBeenCalled();
  });

  it('shows error state when accounts request fails', async () => {
    await reconfigure({ getAccounts: () => throwError(() => new Error('down')) }, positionService);
    expect(text()).toContain('Impossible de charger les comptes');
    expect(positionService.getPositions).not.toHaveBeenCalled();
  });

  it('polls the selected account', async () => {
    await create();
    fixture.componentInstance.selectAccount('account-1');
    await nextTask();
    fixture.detectChanges();
    expect(positionService.getPositions).toHaveBeenCalledWith('account-1');
  });

  it('starts with the account provided by the route query', async () => {
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService, 'account-2');
    await create();

    expect(positionService.getPositions).toHaveBeenCalledWith('account-2');
  });

  it('does not carry a close result into another selected account', async () => {
    positionService.closePosition = vi.fn(() =>
      of({
        commandId: 'cmd-1',
        status: 'UNKNOWN',
        externalOrderId: null,
        failureReason: null,
        resolvedMutationScope: 'scope',
        reconciliationResult: null,
      }),
    );
    await create();
    fixture.componentInstance.confirmFullExposureClose('account-1', positions[0]);
    await nextTask();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="close-results"]')).not.toBeNull();

    fixture.componentInstance.selectAccount('account-2');
    await nextTask();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="close-results"]')).toBeNull();
  });

  it('guards a close command while the first request is in flight', async () => {
    positionService.closePosition = vi.fn(() => new Observable(() => {}));
    await create();

    fixture.componentInstance.showCloseConfirmation(positions[0]);
    fixture.componentInstance.confirmFullExposureClose('account-1', positions[0]);
    fixture.componentInstance.confirmFullExposureClose('account-1', positions[0]);

    expect(positionService.closePosition).toHaveBeenCalledTimes(1);
    expect(fixture.componentInstance.getCloseState('p1', 'account-1').inFlight).toBe(true);
  });

  it('does not silently fall back when the route requests an unavailable account', async () => {
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService, 'missing');
    await create();

    expect(text()).toContain('compte demandé n’est pas disponible');
    expect(positionService.getPositions).not.toHaveBeenCalled();
  });

  it('pnlClass returns correct classes', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.pnlClass(null)).toBe('');
    expect(comp.pnlClass(0)).toBe('');
    expect(comp.pnlClass(10)).toBe('positive');
    expect(comp.pnlClass(-10)).toBe('negative');
  });

  it('protectionStatusLabel returns correct labels', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.protectionStatusLabel('PROTECTED')).toBe('Protégé');
    expect(comp.protectionStatusLabel('MISSING_STOP_LOSS')).toBe('Stop loss manquant');
    expect(comp.protectionStatusLabel('UNKNOWN')).toBe('Inconnu');
  });

  it('protectionStatusClass returns correct classes', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.protectionStatusClass('PROTECTED')).toBe('protected');
    expect(comp.protectionStatusClass('MISSING_STOP_LOSS')).toBe('missing-sl');
    expect(comp.protectionStatusClass('UNKNOWN')).toBe('unknown');
  });

  it('shows Close Exposure button for open position', async () => {
    await create();
    const button = fixture.nativeElement.querySelector('button.btn-close-exposure');
    expect(button).not.toBeNull();
    expect(button.textContent).toContain("Fermer l'exposition");
  });

  it('exposes the local close action without LIVE broker messaging for a PAPER position', async () => {
    const paperPosition = { ...positions[0], source: 'TRADING_CORE' as const };
    positionService.getPositions.mockReturnValue(
      of({ positions: [paperPosition], observedAt: null }),
    );
    await create();

    expect(fixture.nativeElement.querySelector('button.btn-close-exposure')).not.toBeNull();
    expect(text()).not.toContain('Kraken réglera');
  });

  it('no legacy close button exists', async () => {
    await create();
    expect(fixture.nativeElement.querySelector('[close]')).toBeNull();
  });

  // --- Close workflow tests ---

  it('getCloseState creates default state', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    const state = comp.getCloseState('pos-1');
    expect(state.status).toBeNull();
    expect(state.showConfirmation).toBe(false);
    expect(state.commandId).toBeNull();
  });

  it('getCloseState returns same instance for same positionId', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    const s1 = comp.getCloseState('pos-1');
    s1.showConfirmation = true;
    const s2 = comp.getCloseState('pos-1');
    expect(s2.showConfirmation).toBe(true);
  });

  it('showCloseConfirmation toggles confirmation', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    comp.showCloseConfirmation({ positionId: 'p1' } as any);
    expect(comp.getCloseState('p1').showConfirmation).toBe(true);
  });

  it('cancelCloseConfirmation hides confirmation', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    comp.showCloseConfirmation({ positionId: 'p1' } as any);
    comp.cancelCloseConfirmation('p1');
    expect(comp.getCloseState('p1').showConfirmation).toBe(false);
  });

  it('confirmFullExposureClose calls service and updates state', async () => {
    const mockResponse = {
      commandId: 'cmd-1',
      status: 'CREATED',
      externalOrderId: null,
      failureReason: null,
      resolvedMutationScope: 'scope',
      reconciliationResult: null,
    };
    positionService.closePosition = vi.fn(() => of(mockResponse));
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService);
    const comp = TestBed.createComponent(Positions).componentInstance;
    comp.confirmFullExposureClose('account-1', { positionId: 'p1' } as any);

    const state = comp.getCloseState('p1', 'account-1');
    expect(state.status).toBe('CREATED');
    expect(state.commandId).toBe('cmd-1');
    expect(state.showConfirmation).toBe(false);
    expect(positionService.closePosition).toHaveBeenCalled();
  });

  it.each([504, 500, 0, 409])(
    'shows a close request that failed with status %s as uncertain, never as rejected',
    async (status) => {
      positionService.closePosition = vi.fn(() =>
        throwError(() => new HttpErrorResponse({ status })),
      );
      await create();
      fixture.componentInstance.confirmFullExposureClose('account-1', positions[0]);
      await nextTask();
      fixture.detectChanges();

      expect(text()).toContain('Incertain');
      expect(text()).toContain('Vérifiez-la avant de recommencer');
      expect(text()).not.toContain('Rejetée');
      expect(text()).not.toContain('Réconcilier');
      const closeButton = fixture.nativeElement.querySelector('.btn-close-exposure');
      expect(closeButton.disabled).toBe(true);

      fixture.nativeElement.querySelector('[data-testid="close-still-open-button"]').click();
      await nextTask();
      fixture.detectChanges();
      expect(fixture.componentInstance.getCloseState('p1', 'account-1').status).toBeNull();
      expect(positionService.closePosition).toHaveBeenCalledTimes(1);
    },
  );

  it('shows a clear refusal of a close request with its reason', async () => {
    positionService.closePosition = vi.fn(() =>
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'POSITION_ALREADY_CLOSED',
              detail: 'Cette position est déjà fermée.',
              nextStep: 'ACT_FIRST',
            },
          }),
      ),
    );
    await create();
    fixture.componentInstance.confirmFullExposureClose('account-1', positions[0]);
    await nextTask();
    fixture.detectChanges();

    expect(text()).toContain('Rejetée');
    expect(text()).toContain('Cette position est déjà fermée.');
  });

  it('refreshes positions after close and keeps the close result visible', async () => {
    let requestCount = 0;
    positionService.getPositions = vi.fn(() =>
      of({ positions: requestCount++ === 0 ? positions : [], observedAt: null }),
    );
    positionService.closePosition = vi.fn(() =>
      of({
        commandId: 'cmd-closed',
        status: 'CLOSED',
        externalOrderId: 'order-1',
        failureReason: null,
        resolvedMutationScope: 'scope',
        reconciliationResult: 'EXPOSURE_CONFIRMED_ABSENT',
      }),
    );
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService);
    fixture = TestBed.createComponent(Positions);
    fixture.detectChanges();
    await nextTask();
    fixture.detectChanges();

    fixture.componentInstance.confirmFullExposureClose('account-1', positions[0]);
    await nextTask();
    fixture.detectChanges();

    expect(positionService.getPositions).toHaveBeenCalledTimes(2);
    expect(fixture.nativeElement.querySelector('[data-testid="close-results"]')).not.toBeNull();
    expect(text()).toContain('Fermée');
    expect(text()).toContain('BTC/USD');
  });

  it('reconcile calls service when commandId exists', async () => {
    const mockResponse = {
      commandId: 'cmd-2',
      status: 'CLOSED',
      externalOrderId: 'order-2',
      failureReason: null,
      resolvedMutationScope: 'scope-2',
      reconciliationResult: 'EXPOSURE_CONFIRMED_ABSENT',
    };
    positionService.reconcileClose = vi.fn(() => of(mockResponse));
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService);
    fixture = TestBed.createComponent(Positions);
    fixture.detectChanges();
    const comp = fixture.componentInstance;
    const state = comp.getCloseState('p1', 'account-1');
    state.commandId = 'cmd-1';
    state.status = 'ACKNOWLEDGED';
    comp.selectAccount('account-2');
    const requestsBeforeReconciliation = positionService.getPositions.mock.calls.length;
    comp.reconcile('account-1', 'p1');
    await nextTask();
    fixture.detectChanges();

    expect(state.status).toBe('CLOSED');
    expect(state.commandId).toBe('cmd-2');
    expect(state.externalOrderId).toBe('order-2');
    expect(state.resolvedMutationScope).toBe('scope-2');
    expect(state.reconciliationResult).toBe('EXPOSURE_CONFIRMED_ABSENT');
    expect(positionService.reconcileClose).toHaveBeenCalledWith('account-1', 'cmd-1');
    expect(positionService.getPositions.mock.calls.length).toBeGreaterThan(
      requestsBeforeReconciliation,
    );
  });

  it('reconcile does nothing when no commandId', async () => {
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService);
    const comp = TestBed.createComponent(Positions).componentInstance;
    comp.reconcile('account-1', 'p1');
    expect(positionService.reconcileClose).not.toHaveBeenCalled();
  });

  it('reconcile handles error', async () => {
    positionService.reconcileClose = vi.fn(() => throwError(() => new Error('fail')));
    await configureTestingModule({ getAccounts: () => of(accounts) }, positionService);
    const comp = TestBed.createComponent(Positions).componentInstance;
    const state = comp.getCloseState('p1');
    state.commandId = 'cmd-1';
    state.status = 'ACKNOWLEDGED';
    comp.reconcile('account-1', 'p1');
    expect(state.status).toBe('ACKNOWLEDGED');
  });

  it('closeStatusLabel returns correct labels', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.closeStatusLabel(null)).toBe('');
    expect(comp.closeStatusLabel('CREATED')).toBe('Créée');
    expect(comp.closeStatusLabel('SUBMITTED')).toBe('Soumise');
    expect(comp.closeStatusLabel('ACKNOWLEDGED')).toBe('Acceptée');
    expect(comp.closeStatusLabel('REJECTED')).toBe('Rejetée');
    expect(comp.closeStatusLabel('UNKNOWN')).toBe('Incertain');
    expect(comp.closeStatusLabel('CLOSED')).toBe('Fermée');
    expect(comp.closeStatusLabel('NOT_SUBMITTED')).toBe('Non soumise');
  });

  it('closeStatusClass returns correct classes', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.closeStatusClass(null)).toBe('');
    expect(comp.closeStatusClass('CREATED')).toBe('pending');
    expect(comp.closeStatusClass('SUBMITTED')).toBe('pending');
    expect(comp.closeStatusClass('ACKNOWLEDGED')).toBe('acknowledged');
    expect(comp.closeStatusClass('REJECTED')).toBe('rejected');
    expect(comp.closeStatusClass('UNKNOWN')).toBe('unknown');
    expect(comp.closeStatusClass('CLOSED')).toBe('closed');
    expect(comp.closeStatusClass('NOT_SUBMITTED')).toBe('not-submitted');
  });

  it('isActiveStatus returns correct booleans', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.isActiveStatus(null)).toBe(false);
    expect(comp.isActiveStatus('CREATED')).toBe(true);
    expect(comp.isActiveStatus('SUBMITTED')).toBe(true);
    expect(comp.isActiveStatus('ACKNOWLEDGED')).toBe(true);
    expect(comp.isActiveStatus('UNKNOWN')).toBe(true);
    expect(comp.isActiveStatus('CLOSED')).toBe(false);
    expect(comp.isActiveStatus('REJECTED')).toBe(false);
  });

  it('isReconcilable returns correct booleans', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.isReconcilable(null)).toBe(false);
    expect(comp.isReconcilable('CREATED')).toBe(false);
    expect(comp.isReconcilable('ACKNOWLEDGED')).toBe(true);
    expect(comp.isReconcilable('UNKNOWN')).toBe(true);
    expect(comp.isReconcilable('CLOSED')).toBe(false);
  });

  it('reconciliationLabel returns correct labels', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.reconciliationLabel(null)).toBe('');
    expect(comp.reconciliationLabel('EXPOSURE_CONFIRMED_ABSENT')).toBe(
      'Exposition confirmée absente',
    );
    expect(comp.reconciliationLabel('COMMAND_CONFIRMED_NOT_EXECUTED')).toBe(
      'Commande non exécutée',
    );
    expect(comp.reconciliationLabel('RECONCILIATION_INCONCLUSIVE')).toBe(
      'Vérification non concluante. Réessayez dans une minute.',
    );
  });

  it('closeStatusLabel returns correct labels for all statuses', () => {
    const comp = TestBed.createComponent(Positions).componentInstance;
    expect(comp.closeStatusLabel(null)).toBe('');
    expect(comp.closeStatusLabel('CREATED')).toBe('Créée');
    expect(comp.closeStatusLabel('SUBMITTED')).toBe('Soumise');
    expect(comp.closeStatusLabel('ACKNOWLEDGED')).toBe('Acceptée');
    expect(comp.closeStatusLabel('REJECTED')).toBe('Rejetée');
    expect(comp.closeStatusLabel('UNKNOWN')).toBe('Incertain');
    expect(comp.closeStatusLabel('CLOSED')).toBe('Fermée');
    expect(comp.closeStatusLabel('NOT_SUBMITTED')).toBe('Non soumise');
  });

  // --- Helpers ---

  async function configureTestingModule(
    accountProvider: Partial<AccountService>,
    posService: {
      getPositions: ReturnType<typeof vi.fn>;
      getClosedTrades: ReturnType<typeof vi.fn>;
      closePosition: ReturnType<typeof vi.fn>;
      reconcileClose: ReturnType<typeof vi.fn>;
      getUnfinishedCloses: ReturnType<typeof vi.fn>;
    },
    initialAccountId: string | null = null,
  ): Promise<void> {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [Positions],
      providers: [
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: {
              queryParamMap: {
                get: (key: string) => (key === 'accountId' ? initialAccountId : null),
              },
            },
          },
        },
        {
          provide: AccountService,
          useValue: { automaticSynchronization: () => of([]), ...accountProvider },
        },
        { provide: PositionService, useValue: posService },
      ],
    }).compileComponents();
  }

  async function reconfigure(
    accountProvider: Partial<AccountService>,
    posService: {
      getPositions: ReturnType<typeof vi.fn>;
      getClosedTrades: ReturnType<typeof vi.fn>;
      closePosition: ReturnType<typeof vi.fn>;
      reconcileClose: ReturnType<typeof vi.fn>;
      getUnfinishedCloses: ReturnType<typeof vi.fn>;
    },
  ): Promise<void> {
    await configureTestingModule(accountProvider, posService);
    fixture = TestBed.createComponent(Positions);
    fixture.detectChanges();
    await nextTask();
    fixture.detectChanges();
  }

  async function create(): Promise<void> {
    fixture = TestBed.createComponent(Positions);
    fixture.detectChanges();
    await nextTask();
    fixture.detectChanges();
  }

  function nextTask(): Promise<void> {
    return new Promise((resolve) => setTimeout(resolve, 0));
  }

  function text(): string {
    return fixture.nativeElement.textContent;
  }

  function makePosition(
    id: string,
    symbol: string,
    side: 'BUY' | 'SELL',
    pnl: number,
  ): OpenPositionDashboardView {
    const now = new Date().toISOString();
    return {
      positionId: id,
      accountId: 'account-1',
      marketId: 'market-1',
      symbol,
      side,
      quantity: 1,
      entryPrice: 100,
      currentPrice: 100 + pnl,
      stopLoss: null,
      takeProfit: null,
      unrealizedPnl: pnl,
      unrealizedPnlPercentage: pnl,
      brokerUnrealizedPnl: pnl,
      riskAmount: 0,
      riskPercentage: 0,
      exposure: 100 + pnl,
      protectionStatus: 'MISSING_STOP_LOSS',
      marketTradable: true,
      openedAt: now,
      priceOccurredAt: now,
      calculatedAt: now,
      source: 'BROKER',
      valuationStatus: 'FRESH',
      quoteAsset: 'USD',
    };
  }
});
