import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { HttpErrorResponse } from '@angular/common/http';
import { map, Observable, of, Subject, throwError } from 'rxjs';
import { vi } from 'vitest';

import { RiskDecisionResponse, TradePlanResponse } from '../../../core/models/trade-plan.model';
import { ExecutionDto } from '../../../core/models/execution.model';
import { TradePlanService } from '../../../core/services/trade-plan.service';
import { AccountService } from '../../../core/services/account.service';
import { BrokerAccountService } from '../../../core/services/broker-account.service';
import { CTRADER_PROVIDER_REGISTRATION_REFERENCE } from '../../../core/models/broker-account.model';
import { ExecutionService } from '../../../core/services/execution.service';
import { MarketService } from '../../../core/services/market.service';
import { MarketDataStreamService } from '../../../core/services/market-data-stream.service';
import { OpportunityService } from '../../../core/services/opportunity.service';
import { PlanPage } from './plan-page';

function fakePlan(status: string, version = 1): TradePlanResponse {
  return {
    id: 'tp-1',
    version,
    previousVersion: null,
    status,
    planningContextId: 'ctx-1',
    planningContextVersion: 1,
    contextCapturedAt: '2025-01-01T00:00:00Z',
    instrument: 'BTC/EUR',
    direction: 'LONG',
    entryType: 'MARKET',
    entryPrice: 100,
    stopLoss: 95,
    takeProfits: [110, 120],
    quantity: 1,
    notional: 100,
    monetaryRisk: 5,
    riskReward: 2.0,
    expiresAt: '2025-01-02T00:00:00Z',
    thesis: 'Breakout above resistance',
    opportunityIds: [],
    observationIds: [],
    aiAnalysisIds: [],
    confirmationConditions: [],
    invalidationConditions: [],
    managementRules: [],
    createdAt: '2025-01-01T00:00:00Z',
    tradingAccountId: 'acc-1',
  };
}

function fakeRiskDecision(decision: string): RiskDecisionResponse {
  return {
    evaluationId: 'eval-1',
    tradePlanId: 'tp-1',
    tradePlanVersion: 1,
    accountId: 'acc-1',
    status: 'COMPLETED',
    decision: decision as RiskDecisionResponse['decision'],
    approved: decision !== 'REJECTED',
    reasons: [],
    warnings: [],
    evaluatedAt: '2025-01-01T00:00:00Z',
  };
}

function mockActivatedRoute(params: Record<string, string>) {
  return {
    paramMap: of({
      get: (key: string) => params[key] ?? null,
      has: (key: string) => key in params,
      getAll: () => [],
      keys: Object.keys(params),
    }),
  };
}

const opportunityServiceMock = {
  findById: vi.fn((): Observable<unknown> => of({ strategy: null })),
};

const accountServiceMock = {
  getAccount: vi.fn((id: string): Observable<unknown> => of({ accountId: id, name: '' })),
  refreshOldFacts: vi.fn((): Observable<unknown> => of({ result: 'RECENT' })),
};

const brokerAccountServiceMock = {
  list: vi.fn((): Observable<unknown> => of([])),
};

const marketServiceMock = {
  findAll: () =>
    of([
      {
        marketId: 'market-1',
        provider: 'test',
        symbol: 'BTC/EUR',
        baseAsset: 'BTC',
        quoteAsset: 'EUR',
        marketState: {
          tradingStatus: 'OPEN',
          tradable: true,
          closureReason: '',
          lastUpdated: '2025-01-01T00:00:00Z',
        },
        marketConstraints: {
          minimumOrderSize: 0,
          minimumCost: 0,
          tickSize: 0,
          quantityPrecision: 8,
          pricePrecision: 2,
        },
      },
    ]),
  findOhlcHistory: () => of([]),
  subscribe: () => of(undefined),
};

const marketDataStreamServiceMock = {
  streamTicker: () =>
    of({
      marketId: 'market-1',
      provider: 'test',
      symbol: 'BTC/EUR',
      streamType: 'TICKER' as const,
      bid: 99.9,
      ask: 100.1,
      last: 100,
      volume: 12,
      occurredAt: '2025-01-01T00:00:00Z',
    }),
};

const routerMock = { navigate: vi.fn() };

describe('PlanPage', () => {
  let fixture: ComponentFixture<PlanPage>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        { provide: MarketService, useValue: marketServiceMock },
        { provide: MarketDataStreamService, useValue: marketDataStreamServiceMock },
      ],
    });
  });

  function configureMocks(
    plan$: Observable<TradePlanResponse> = of(fakePlan('PROPOSED')),
    decide$: Observable<TradePlanResponse> = of(fakePlan('ACCEPTED')),
    risk$: Observable<RiskDecisionResponse> = of(fakeRiskDecision('APPROVED')),
    validate$: Observable<unknown> = of({ id: 'exec-1', status: 'VALIDATED' }),
    params: Record<string, string> = { planId: 'tp-1', version: '1' },
  ) {
    const tradePlanService = {
      getPlan: () => plan$,
      getClientDecision: () => of(null),
      getAgentPreparation: () => of(null),
      getLatestRiskEvaluation: () => of(null),
      decide: () => decide$,
      evaluateRisk: () => risk$,
    };
    const executionService = {
      validate: () => validate$,
      execute: () => of({ id: 'exec-1', status: 'COMPLETED' } as any),
      list: () => of([]),
      getExecution: () => of({ id: 'exec-1', status: 'CREATED' } as any),
    };
    return TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute(params) },
        { provide: Router, useValue: routerMock },
        { provide: TradePlanService, useValue: tradePlanService },
        { provide: ExecutionService, useValue: executionService },
        { provide: MarketService, useValue: marketServiceMock },
      ],
    });
  }

  it('shows proposal state with accept/reject buttons', () => {
    configureMocks();
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    const card = fixture.nativeElement.querySelector('[data-testid="proposal-state"]');
    expect(card).toBeTruthy();
    expect(card.textContent).toContain('BTC/EUR');
    expect(card.textContent).toContain('1.0000');
    expect(card.textContent).toContain('100.00');
    expect(fixture.nativeElement.querySelector('[data-testid="market-context"]')).toBeTruthy();
    expect(
      fixture.nativeElement.querySelector('[data-testid="accept-and-evaluate-risk-button"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="reject-button"]')).toBeTruthy();
  });

  describe('decision taken in a client', () => {
    const banner = () => fixture.nativeElement.querySelector('[data-testid="client-decision"]');
    const open = (decision$: Observable<unknown>) => {
      configureMocks(of(fakePlan('ACCEPTED', 2)));
      vi.spyOn(TestBed.inject(TradePlanService), 'getClientDecision').mockReturnValue(
        decision$ as never,
      );
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();
    };

    it('shows which agent submitted it', () => {
      open(of({ decision: 'ACCEPT', agentName: 'Claude', decidedAt: '2026-12-28T10:00:00Z' }));
      expect(banner().textContent).toContain('Accepted in a form');
      expect(banner().textContent).toContain('Claude');
    });

    it('shows nothing for a plan decided on the web or when it cannot be read', () => {
      open(of(null));
      expect(banner()).toBeNull();
      TestBed.resetTestingModule();
      open(throwError(() => new Error('down')));
      expect(banner()).toBeNull();
      expect(fixture.nativeElement.querySelector('[data-testid="accepted-state"]')).toBeTruthy();
    });
  });

  describe('plan prepared by an agent', () => {
    const banner = () => fixture.nativeElement.querySelector('[data-testid="agent-preparation"]');
    const open = (preparation$: Observable<unknown>) => {
      configureMocks();
      vi.spyOn(TestBed.inject(TradePlanService), 'getAgentPreparation').mockReturnValue(
        preparation$ as never,
      );
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();
    };

    it('names the agent', () => {
      open(of({ agentName: 'Claude', preparedAt: '2026-12-28T10:00:00Z' }));
      expect(banner().textContent).toContain('Prepared by the agent Claude');
    });

    it('shows nothing for a plan of the trader', () => {
      open(of(null));
      expect(banner()).toBeNull();
    });

    it('says when it could not be checked', () => {
      open(throwError(() => new Error('down')));
      expect(banner().textContent).toContain('could not check');
      expect(fixture.nativeElement.querySelector('[data-testid="proposal-state"]')).toBeTruthy();
    });
  });

  describe('risk already evaluated', () => {
    const element = (id: string) => fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
    const open = (risk$: Observable<unknown>) => {
      configureMocks(of(fakePlan('ACCEPTED', 2)));
      vi.spyOn(TestBed.inject(TradePlanService), 'getLatestRiskEvaluation').mockReturnValue(
        risk$ as never,
      );
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();
    };

    it('shows the stored result without offering to execute', () => {
      open(
        of({
          ...fakeRiskDecision('REJECTED'),
          reasons: [{ code: 'MAX_POSITION_RISK', message: 'Too much risk' }],
        }),
      );
      expect(element('stored-risk').textContent).toContain('REJECTED');
      expect(element('stored-risk').textContent).toContain('Too much risk');
      expect(element('evaluate-risk-button').textContent).toContain('Evaluate Risk Again');
      expect(element('execute-button')).toBeNull();
    });

    it('continues with a stored approval instead of asking for another one', () => {
      open(of(fakeRiskDecision('APPROVED')));
      const validate = vi.spyOn(TestBed.inject(ExecutionService), 'validate');

      expect(element('evaluate-risk-button')).toBeNull();
      expect(element('risk-checked-again')).toBeTruthy();
      element('execute-button').click();

      expect(validate).toHaveBeenCalledWith(
        expect.objectContaining({ tradePlanVersion: 2, evaluationId: 'eval-1' }),
        expect.any(String),
      );
    });

    it('shows the sentence of the service with the measured value and the limit', () => {
      const detail = 'Valeur totale des positions : 213,5 % du capital, limite 200 %';
      open(
        of({
          ...fakeRiskDecision('REJECTED'),
          reasons: [{ code: 'MAX_EXPOSURE', message: 'maximum-exposure', detail }],
        }),
      );

      expect(element('stored-risk').textContent).toContain(detail);
      expect(element('stored-risk').textContent).not.toContain('maximum-exposure');
    });

    it('keeps the page usable without a result or when it cannot be read', () => {
      for (const risk$ of [of(null), throwError(() => new Error('down'))]) {
        TestBed.resetTestingModule();
        open(risk$);
        expect(element('stored-risk')).toBeNull();
        expect(element('evaluate-risk-button').textContent.trim()).toBe('Evaluate Risk');
      }
    });
  });

  describe('market of a manual plan', () => {
    const useEurUsdMarkets = (...identities: [string, string, string][]) => {
      const findOhlcHistory = vi.fn(() => of([]));
      TestBed.overrideProvider(MarketService, {
        useValue: {
          ...marketServiceMock,
          findOhlcHistory,
          findAll: () =>
            marketServiceMock.findAll().pipe(
              map(([market]) =>
                identities.map(([marketId, provider, productType]) => ({
                  ...market,
                  marketId,
                  provider,
                  productType,
                  symbol: 'EUR/USD',
                })),
              ),
            ),
        },
      });
      return findOhlcHistory;
    };

    const manualPlan = (): TradePlanResponse => ({
      ...fakePlan('PROPOSED'),
      instrument: 'EUR/USD',
      instrumentProvider: 'CTRADER',
      instrumentProductType: 'CFD',
    });

    it('shows the exact provider and product when several markets share the symbol', () => {
      configureMocks(of(manualPlan()));
      const findOhlcHistory = useEurUsdMarkets(
        ['kraken-spot', 'KRAKEN', 'SPOT'],
        ['ctrader-spot', 'CTRADER', 'SPOT'],
        ['ctrader-cfd', 'CTRADER', 'CFD'],
      );
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();

      expect(findOhlcHistory).toHaveBeenCalledTimes(1);
      expect(findOhlcHistory).toHaveBeenCalledWith('ctrader-cfd', expect.anything(), 24);
    });

    it('never falls back to another market with the same symbol', () => {
      configureMocks(of(manualPlan()));
      const findOhlcHistory = useEurUsdMarkets(['kraken-spot', 'KRAKEN', 'SPOT']);
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();

      expect(findOhlcHistory).not.toHaveBeenCalled();
      expect(fixture.nativeElement.querySelector('[data-testid="market-context"]')).toBeFalsy();
    });
  });

  it('shows origin context and returns to the decision cockpit', () => {
    const plan = {
      ...fakePlan('PROPOSED'),
      originContext: {
        originType: 'OPPORTUNITY' as const,
        accountId: 'acc-1',
        opportunityId: 'opp-1',
        opportunityVersion: 2,
        marketId: 'market-1',
        sourceScanId: 'scan-1',
        currentOpportunityStatus: 'EXPIRED',
        currentValidFrom: '2025-01-01T00:00:00Z',
        currentValidUntil: '2025-01-02T00:00:00Z',
        returnAvailable: true,
        unavailableReason: null,
      },
    };
    configureMocks(of(plan));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="origin-context"]')).toBeTruthy();
    fixture.nativeElement.querySelector('[data-testid="return-to-cockpit-button"]').click();
    expect(routerMock.navigate).toHaveBeenCalledWith(['/decision-workspace'], {
      queryParams: {
        accountId: 'acc-1',
        marketId: 'market-1',
        opportunityId: 'opp-1',
        opportunityVersion: 2,
        sourceScanId: 'scan-1',
      },
    });
  });

  describe('strategy behind the plan', () => {
    const originContext = {
      originType: 'OPPORTUNITY' as const,
      accountId: 'acc-1',
      opportunityId: 'opp-1',
      opportunityVersion: 2,
      marketId: 'market-1',
      sourceScanId: null,
      currentOpportunityStatus: 'ACTIVE',
      currentValidFrom: null,
      currentValidUntil: null,
      returnAvailable: false,
      unavailableReason: null,
    };

    async function notice(plan: TradePlanResponse): Promise<string | undefined> {
      configureMocks(of(plan));
      fixture = TestBed.createComponent(PlanPage);
      await fixture.whenStable();
      return fixture.nativeElement.querySelector('[data-testid="strategy-notice"]')?.textContent;
    }

    it('is shown as not validated before the plan is accepted', async () => {
      opportunityServiceMock.findById.mockReturnValue(
        of({
          strategy: { strategyId: 's', version: 1, name: 'Test', validationStatus: 'UNVALIDATED' },
        }),
      );

      expect(await notice({ ...fakePlan('PROPOSED'), originContext })).toContain(
        'Stratégie non validée',
      );
      expect(opportunityServiceMock.findById).toHaveBeenCalledWith('opp-1');
      expect(
        fixture.nativeElement.querySelector('[data-testid="accept-and-evaluate-risk-button"]'),
      ).toBeTruthy();
    });

    it('is shown as unknown when the opportunity cannot be read', async () => {
      opportunityServiceMock.findById.mockReturnValue(throwError(() => new Error('down')));

      expect(await notice({ ...fakePlan('PROPOSED'), originContext })).toContain(
        'Validation de la stratégie inconnue',
      );
    });

    it('is not shown for a manual plan', async () => {
      expect(
        await notice({
          ...fakePlan('PROPOSED'),
          originContext: { ...originContext, originType: 'MANUAL', opportunityId: null },
        }),
      ).toBeUndefined();
    });
  });

  it('shows accepted state with evaluate risk button', () => {
    configureMocks(
      of({
        ...fakePlan('ACCEPTED'),
        originContext: {
          originType: 'OPPORTUNITY',
          accountId: 'acc-1',
          opportunityId: 'opp-1',
          opportunityVersion: 1,
          marketId: 'market-1',
          sourceScanId: null,
          currentOpportunityStatus: 'ACTIVE',
          currentValidFrom: '2025-01-01T00:00:00Z',
          currentValidUntil: null,
          returnAvailable: true,
          unavailableReason: null,
        },
      }),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="accepted-state"]')).toBeTruthy();
    expect(
      fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="origin-context"]')).toBeTruthy();
  });

  it('shows rejected state', () => {
    configureMocks(of(fakePlan('REJECTED')));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('[data-testid="rejected-state"]')).toBeTruthy();
  });

  it('shows execution-ready state for APPROVED risk decision', () => {
    configureMocks(
      of(fakePlan('ACCEPTED')),
      of(fakePlan('ACCEPTED')),
      of(fakeRiskDecision('APPROVED')),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-ready-state"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="execute-button"]')).toBeTruthy();
  });

  const eurUsdPlan = (status: string, version = 1): TradePlanResponse => ({
    ...fakePlan(status, version),
    instrument: 'EUR/USD',
    entryPrice: null,
    stopLoss: 1.17432,
    takeProfits: [1.18125, 1.18567],
    quantity: 1000,
    tradingAccountId: 'ftmo-account',
  });

  const useEurUsdCfdMarket = () =>
    TestBed.overrideProvider(MarketService, {
      useValue: {
        ...marketServiceMock,
        findAll: () =>
          marketServiceMock
            .findAll()
            .pipe(map(([market]) => [{ ...market, symbol: 'EUR/USD', productType: 'CFD' }])),
      },
    });

  const readback = () =>
    Array.from<Element>(
      fixture.nativeElement.querySelectorAll('[data-testid="order-readback"] .fact'),
    ).map((fact) =>
      Array.from(fact.children)
        .map((child) => child.textContent?.replace(/\s+/g, ' ').trim())
        .join(': '),
    );

  it('reads the complete order back with exact prices before Execute Trade', () => {
    configureMocks(of(eurUsdPlan('ACCEPTED')));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]').click();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="execute-button"]')).toBeTruthy();
    expect(readback()).toEqual([
      'Order type: MARKET',
      'Quantity: 1,000',
      'Entry price: At market',
      'Stop loss: 1.17432',
      'Take profits: 1.18125, 1.18567',
      'Planned loss: 5.00',
      'Account: ftmo-account',
      expect.stringContaining('Expires: Jan'),
    ]);
  });

  it('shows the live price, its distance to the plan and the account name where the order is sent', () => {
    configureMocks(of({ ...eurUsdPlan('ACCEPTED', 2), direction: 'SHORT' }));
    useEurUsdCfdMarket();
    accountServiceMock.getAccount.mockReturnValueOnce(of({ name: 'FTMO 100K' }));
    vi.spyOn(TestBed.inject(TradePlanService), 'getLatestRiskEvaluation').mockReturnValue(
      of({
        ...fakeRiskDecision('APPROVED_WITH_WARNINGS'),
        warnings: [{ code: 'W', ruleVersion: null, severity: 'WARNING', message: 'Attention' }],
      }),
    );
    vi.spyOn(TestBed.inject(TradePlanService), 'getAgentPreparation').mockReturnValue(
      of({ agentName: 'Claude', preparedAt: '2025-01-01T00:00:00Z', referencePrice: '100.4' }),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    const state = fixture.nativeElement.querySelector('[data-testid="execution-ready-state"]');
    // A sale leaves at the bid.
    expect(state.querySelector('[data-testid="plan-live-price-value"]').textContent).toBe('99.90');
    expect(state.querySelector('[data-testid="plan-price-gap"]').textContent).toBe(
      'Prix du plan : 100.40. Écart : 0.50, en votre défaveur.',
    );
    expect(state.querySelector('[data-testid="price-old"]')).toBeTruthy();
    expect(readback()).toContain('Account: FTMO 100K');
    expect(state.querySelector('[data-testid="execute-button"]').disabled).toBe(false);
    // The button is always visible: a warning must come before the order, not under it.
    const warning = state.querySelector('.risk-details');
    const order = state.querySelector('[data-testid="order-readback"]');
    expect(warning.compareDocumentPosition(order)).toBe(Node.DOCUMENT_POSITION_FOLLOWING);
    fixture.destroy();
  });

  // The market is at 99.90 / 100.10 and the plan was measured at 100.
  describe('levels expected at the live price', () => {
    const open = (
      plan: Partial<TradePlanResponse>,
      executionMode = 'LIVE',
      provider = CTRADER_PROVIDER_REGISTRATION_REFERENCE,
    ) => {
      configureMocks(
        of({ ...eurUsdPlan('ACCEPTED', 2), referencePrice: 100, ...plan } as TradePlanResponse),
      );
      useEurUsdCfdMarket();
      accountServiceMock.getAccount.mockReturnValue(of({ name: 'FTMO', brokerAccountId: 'b' }));
      brokerAccountServiceMock.list.mockReturnValue(of([{ id: 'b', executionMode, provider }]));
      vi.spyOn(TestBed.inject(TradePlanService), 'getLatestRiskEvaluation').mockReturnValue(
        of(fakeRiskDecision('APPROVED')),
      );
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();
      return fixture.nativeElement.querySelector('[data-testid="plan-expected-levels"]')
        ?.textContent;
    };
    const short = { direction: 'SHORT', stopLoss: 102, takeProfits: [97] };

    afterEach(() => {
      accountServiceMock.getAccount.mockImplementation((id: string) =>
        of({ accountId: id, name: '' }),
      );
      brokerAccountServiceMock.list.mockReturnValue(of([]));
      fixture.destroy();
    });

    it('moves the stop and the target of a sale with the bid', () => {
      expect(open(short)).toContain(
        'stop attendu : 101.90 (plan : 102.00), objectif attendu : 96.90 (plan : 97.00).',
      );
    });

    it('moves the stop and the target of a purchase with the ask', () => {
      expect(open({ direction: 'LONG', stopLoss: 98, takeProfits: [103] })).toContain(
        'stop attendu : 98.10 (plan : 98.00), objectif attendu : 103.10 (plan : 103.00).',
      );
    });

    it.each([
      ['a simulated account', {}, 'PAPER', undefined],
      ['another broker', {}, 'LIVE', 'another-broker'],
      ['a limit entry', { entryType: 'LIMIT', entryPrice: 100 }, 'LIVE', undefined],
      ['a missing reference price', { referencePrice: null }, 'LIVE', undefined],
    ])('shows nothing for %s', (_case, plan, mode, provider) => {
      expect(open({ ...short, ...plan }, mode, provider)).toBeUndefined();
    });
  });

  // The market is at 99.90 / 100.10.
  it.each([
    ['SHORT', 99.9, false, 'Prix limite d’entrée : 99.90. Reste 0.00 avant la limite.'],
    ['SHORT', 100, true, 'Prix limite d’entrée : 100.00, dépassé de 0.10.'],
    ['LONG', 100.3, false, 'Prix limite d’entrée : 100.30. Reste 0.20 avant la limite.'],
    ['LONG', 100, true, 'Prix limite d’entrée : 100.00, dépassé de 0.10.'],
  ])('%s with the limit %s: the order button is disabled = %s', (direction, limit, off, text) => {
    configureMocks(of({ ...eurUsdPlan('ACCEPTED', 2), direction, entryPriceLimit: limit }));
    useEurUsdCfdMarket();
    vi.spyOn(TestBed.inject(TradePlanService), 'getLatestRiskEvaluation').mockReturnValue(
      of(fakeRiskDecision('APPROVED')),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    const page = fixture.nativeElement;
    expect(page.querySelector('[data-testid="execute-button"]').disabled).toBe(off);
    expect(page.querySelector('[data-testid="plan-price-limit"]').textContent).toContain(text);
    expect(readback().join()).toContain(direction === 'LONG' ? '(maximum' : '(minimum');
    fixture.destroy();
  });

  it('keeps the send screen usable when the market has no live price', () => {
    configureMocks(of(eurUsdPlan('ACCEPTED')));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]').click();
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="live-price-unavailable"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="execute-button"]')).toBeTruthy();
  });

  it('gives the time between the plan of the agent and the order, only when it is known', () => {
    configureMocks();
    const page = TestBed.createComponent(PlanPage).componentInstance;
    const execution = { createdAt: '2026-12-30T13:30:14Z' } as never;

    expect(page.timeToOrder('2026-12-30T13:22:29Z', execution)).toBe('7 min 45 s');
    expect(page.timeToOrder(undefined, execution)).toBeNull();
  });

  it('reads the order back before continuing an authorized execution', () => {
    configureMocks(of(eurUsdPlan('READY_TO_EXECUTE', 4)));
    TestBed.overrideProvider(ExecutionService, {
      useValue: {
        list: () =>
          of([{ id: 'exec-1', tradePlanId: 'tp-1', tradePlanVersion: 4, status: 'CREATED' }]),
        getExecution: () => of({ id: 'exec-1', status: 'CREATED' }),
      },
    });
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="resume-authorized-execution-button"]'),
    ).toBeTruthy();
    expect(readback()).toContain('Stop loss: 1.17432');
  });

  it.each([
    ['PROPOSED', 'proposal-state'],
    ['ACCEPTED', 'accepted-state'],
  ])('keeps every entered price decimal on a %s plan', (status, testId) => {
    configureMocks(of(eurUsdPlan(status)));
    useEurUsdCfdMarket();
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    const text = fixture.nativeElement.querySelector(`[data-testid="${testId}"]`).textContent;

    expect(text).toContain('1.17432');
    expect(text).toContain('1.18125');
    expect(text).toContain('At market');
  });

  it('shows the exact entry price of a limit plan', () => {
    configureMocks(of({ ...eurUsdPlan('ACCEPTED'), entryType: 'LIMIT', entryPrice: 1.17654 }));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('1.17654');
    expect(fixture.nativeElement.textContent).not.toContain('At market');
  });

  it('keeps the average fill price exact', () => {
    configureMocks(of(eurUsdPlan('EXECUTED')));
    const execution = {
      id: 'exec-1',
      tradePlanId: 'tp-1',
      tradePlanVersion: 1,
      status: 'COMPLETED',
      filledQuantity: 1000,
      averageFillPrice: 1.17651,
      totalFees: null,
    };
    TestBed.overrideProvider(ExecutionService, {
      useValue: { list: () => of([execution]), getExecution: () => of(execution) },
    });
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('1.17651');
  });

  it('labels a CFD market as CFD', () => {
    configureMocks(of(eurUsdPlan('PROPOSED')));
    useEurUsdCfdMarket();
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    const context = fixture.nativeElement.querySelector('[data-testid="market-context"]');

    expect(context.textContent).toContain('CFD');
    expect(context.textContent).not.toContain('Spot');
  });

  describe('on a page opened from another computer over plain HTTP', () => {
    const UUID = /^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/;
    const browserCrypto = globalThis.crypto;

    afterEach(() => {
      vi.unstubAllGlobals();
      vi.restoreAllMocks();
    });

    function click(testId: string): void {
      fixture.nativeElement.querySelector(`[data-testid="${testId}"]`).click();
      fixture.detectChanges();
    }

    function text(): string {
      return fixture.nativeElement.textContent;
    }

    function open() {
      configureMocks(undefined, of(fakePlan('ACCEPTED', 2)));
      const plans = TestBed.inject(TradePlanService);
      const executions = TestBed.inject(ExecutionService);
      const calls = {
        decide: vi.spyOn(plans, 'decide'),
        evaluateRisk: vi.spyOn(plans, 'evaluateRisk'),
        validate: vi.spyOn(executions, 'validate'),
        execute: vi.spyOn(executions, 'execute'),
      };
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();
      return calls;
    }

    it('goes from the acceptance to the order without crypto.randomUUID', () => {
      vi.stubGlobal('crypto', {
        getRandomValues: (bytes: Uint8Array<ArrayBuffer>) => browserCrypto.getRandomValues(bytes),
      });
      const calls = open();

      click('accept-and-evaluate-risk-button');
      expect(calls.evaluateRisk).toHaveBeenCalledExactlyOnceWith(
        'tp-1',
        2,
        'acc-1',
        expect.stringMatching(UUID),
      );

      click('execute-button');
      expect(calls.validate).toHaveBeenCalledExactlyOnceWith(
        expect.objectContaining({ tradePlanId: 'tp-1', tradePlanVersion: 2 }),
        expect.stringMatching(UUID),
      );
      expect(calls.execute).toHaveBeenCalledExactlyOnceWith('exec-1');
    });

    it('says which step failed when the page cannot prepare it, and stays usable', () => {
      vi.spyOn(console, 'error').mockImplementation(() => undefined);
      vi.stubGlobal('crypto', {});
      const calls = open();

      click('accept-and-evaluate-risk-button');
      expect(text()).toContain('Risque non évalué');
      expect(text()).toContain('rien n’a été envoyé');
      expect(text()).not.toContain('Décision non confirmée');
      expect(calls.evaluateRisk).not.toHaveBeenCalled();

      vi.stubGlobal('crypto', browserCrypto);
      click('retry-command-button');
      expect(calls.decide).toHaveBeenCalledTimes(1);
      expect(calls.evaluateRisk).toHaveBeenCalledTimes(1);

      vi.stubGlobal('crypto', {});
      click('execute-button');
      expect(text()).toContain('Aucun nouvel ordre envoyé');
      expect(calls.validate).not.toHaveBeenCalled();
      expect(calls.execute).not.toHaveBeenCalled();
    });

    it('says that the live prices are interrupted when their connection is refused', () => {
      vi.spyOn(marketDataStreamServiceMock, 'streamTicker').mockReturnValue(
        throwError(() => new Error('refused')) as never,
      );
      open();
      expect(
        fixture.nativeElement.querySelector('[data-testid="live-price-interrupted"]'),
      ).toBeTruthy();
      fixture.destroy();
    });
  });

  it('accepts before evaluating risk and uses the accepted plan version', () => {
    const decide = vi.fn(() => of(fakePlan('ACCEPTED', 2)));
    const evaluateRisk = vi.fn(() => of(fakeRiskDecision('APPROVED')));
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }) },
        {
          provide: TradePlanService,
          useValue: {
            getPlan: () => of(fakePlan('PROPOSED', 1)),
            getClientDecision: () => of(null),
            getAgentPreparation: () => of(null),
            getLatestRiskEvaluation: () => of(null),
            decide,
            evaluateRisk,
          },
        },
        {
          provide: ExecutionService,
          useValue: {
            list: () => of([]),
            validate: () => of({ id: 'exec-1', status: 'VALIDATED' }),
            execute: () => of({ id: 'exec-1', status: 'COMPLETED' }),
          },
        },
        { provide: MarketService, useValue: marketServiceMock },
      ],
    });

    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="accept-and-evaluate-risk-button"]')?.click();
    fixture.detectChanges();

    expect(decide).toHaveBeenCalledWith('tp-1', 1, 'ACCEPT');
    // A reload must open the accepted version.
    expect(navigate).toHaveBeenCalledWith(['/trade-planning/plans', 'tp-1', 'versions', 2], {
      replaceUrl: true,
      queryParamsHandling: 'preserve',
    });
    expect(evaluateRisk).toHaveBeenCalledWith('tp-1', 2, 'acc-1', expect.any(String));
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-ready-state"]'),
    ).toBeTruthy();
  });

  it('retains the accepted plan when chained risk evaluation fails', () => {
    const decide = vi.fn(() => of(fakePlan('ACCEPTED', 2)));
    const evaluateRisk = vi.fn(() => throwError(() => new Error('risk unavailable')));
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }) },
        {
          provide: TradePlanService,
          useValue: {
            getPlan: () => of(fakePlan('PROPOSED', 1)),
            getClientDecision: () => of(null),
            getAgentPreparation: () => of(null),
            getLatestRiskEvaluation: () => of(null),
            decide,
            evaluateRisk,
          },
        },
        { provide: ExecutionService, useValue: { list: () => of([]) } },
        { provide: MarketService, useValue: marketServiceMock },
      ],
    });

    vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="accept-and-evaluate-risk-button"]')?.click();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="error-state"]')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain(
      'Le plan est accepté, mais son risque n’a pas pu être évalué',
    );
    expect(
      fixture.nativeElement.querySelector('[data-testid="retry-command-button"]'),
    ).toBeTruthy();
    expect(evaluateRisk).toHaveBeenCalledWith('tp-1', 2, 'acc-1', expect.any(String));
  });

  it('clicking execute triggers execution flow and shows result', () => {
    configureMocks(
      of(fakePlan('ACCEPTED')),
      of(fakePlan('ACCEPTED')),
      of(fakeRiskDecision('APPROVED')),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="execute-button"]')?.click();
    fixture.detectChanges();
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-result-state"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="execution-context"]')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('BTC/EUR');
    expect(fixture.nativeElement.textContent).toContain('acc-1');
    expect(fixture.nativeElement.querySelector('[data-testid="positions-link"]')).toBeTruthy();
  });

  it('says that the plan is finished when the price passed its limit', () => {
    const reason = 'Le prix de vente (1.0598) est au-dessous de votre limite (1.0599).';
    configureMocks(of(fakePlan('ACCEPTED')));
    vi.spyOn(TestBed.inject(ExecutionService), 'execute').mockReturnValue(
      of({
        id: 'exec-1',
        status: 'RISK_REVALIDATION_REJECTED',
        failureCode: 'ENTRY_PRICE_LIMIT_EXCEEDED',
        failureReason: reason,
      } as ExecutionDto),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]').click();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="execute-button"]').click();
    fixture.detectChanges();

    const page = fixture.nativeElement;
    expect(page.querySelector('.failure-reason').textContent).toContain(reason);
    // On a phone the buttons cover the end of the page: the reason comes first.
    const facts = page.querySelector('[data-testid="execution-context"]');
    expect(page.querySelector('.failure-reason').compareDocumentPosition(facts)).toBe(
      Node.DOCUMENT_POSITION_FOLLOWING,
    );
    expect(page.querySelector('[data-testid="time-to-order"]')).toBeNull();
    const refusal = page.querySelector('[data-testid="entry-price-refusal"]').textContent;
    expect(refusal).toContain('Aucun ordre n’a été envoyé. Ce plan est terminé');
    expect(page.querySelector('[data-testid="retry-t1-button"]')).toBeNull();
  });

  it('retries T1 on the existing execution without validating a new intent', () => {
    const validate = vi.fn(() => of({ id: 'exec-1', status: 'VALIDATED' }));
    const execute = vi.fn(() => of({ id: 'exec-1', status: 'RISK_REVALIDATION_UNAVAILABLE' }));
    const retryT1 = vi.fn(() => of({ id: 'exec-1', status: 'COMPLETED' }));
    const plan = fakePlan('ACCEPTED');

    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }) },
        {
          provide: TradePlanService,
          useValue: {
            getPlan: () => of(plan),
            getClientDecision: () => of(null),
            getAgentPreparation: () => of(null),
            getLatestRiskEvaluation: () => of(null),
            decide: () => of(plan),
            evaluateRisk: () => of(fakeRiskDecision('APPROVED')),
          },
        },
        {
          provide: ExecutionService,
          useValue: {
            validate,
            execute,
            retryT1,
            list: () => of([]),
            getExecution: () => of({ id: 'exec-1', status: 'CREATED' }),
          },
        },
        { provide: MarketService, useValue: marketServiceMock },
      ],
    });

    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="execute-button"]')?.click();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="retry-t1-button"]')?.click();
    fixture.detectChanges();

    expect(validate).toHaveBeenCalledTimes(1);
    expect(execute).toHaveBeenCalledTimes(1);
    expect(retryT1).toHaveBeenCalledWith('exec-1');
  });

  it('does not show execute button for REJECTED risk decision', () => {
    configureMocks(
      of(fakePlan('ACCEPTED')),
      of(fakePlan('ACCEPTED')),
      of(fakeRiskDecision('REJECTED')),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-ready-state"]'),
    ).toBeFalsy();
    expect(fixture.nativeElement.querySelector('[data-testid="execute-button"]')).toBeFalsy();
  });

  it('renders persisted risk-validated plans without offering a new risk evaluation', () => {
    configureMocks(of(fakePlan('RISK_VALIDATED')));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="risk-validated-state"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')).toBeFalsy();
  });

  it('resumes an existing authorized execution intent without evaluating risk again', () => {
    const plan = fakePlan('READY_TO_EXECUTE', 4);
    const evaluateRisk = vi.fn(() => of(fakeRiskDecision('APPROVED')));
    const execute = vi.fn(() => of({ id: 'exec-1', status: 'COMPLETED' } as any));
    const tradePlanService = {
      getPlan: () => of(plan),
      getClientDecision: () => of(null),
      getAgentPreparation: () => of(null),
      getLatestRiskEvaluation: () => of(null),
      decide: () => of(plan),
      evaluateRisk,
    };
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '4' }) },
        { provide: TradePlanService, useValue: tradePlanService },
        {
          provide: ExecutionService,
          useValue: {
            list: () =>
              of([{ id: 'exec-1', tradePlanId: 'tp-1', tradePlanVersion: 4, status: 'CREATED' }]),
            getExecution: () => of({ id: 'exec-1', status: 'CREATED' }),
            execute,
          },
        },
      ],
    });

    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement
      .querySelector('[data-testid="resume-authorized-execution-button"]')
      ?.click();
    fixture.detectChanges();

    expect(evaluateRisk).not.toHaveBeenCalled();
    expect(execute).toHaveBeenCalledWith('exec-1');
  });

  it('does not recover an authorized execution from another plan version', () => {
    const plan = fakePlan('READY_TO_EXECUTE', 4);
    const execute = vi.fn(() => of({ id: 'exec-1', status: 'COMPLETED' } as any));
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '4' }) },
        {
          provide: TradePlanService,
          useValue: {
            getPlan: () => of(plan),
            getClientDecision: () => of(null),
            getAgentPreparation: () => of(null),
            getLatestRiskEvaluation: () => of(null),
          },
        },
        {
          provide: ExecutionService,
          useValue: {
            list: () =>
              of([{ id: 'exec-1', tradePlanId: 'tp-1', tradePlanVersion: 3, status: 'CREATED' }]),
            execute,
          },
        },
      ],
    });

    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="resume-authorized-execution-button"]'),
    ).toBeFalsy();
    expect(execute).not.toHaveBeenCalled();
  });

  it('exposes unknown broker outcomes with reconciliation instead of polling forever', () => {
    const plan = fakePlan('READY_TO_EXECUTE');
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }) },
        {
          provide: TradePlanService,
          useValue: {
            getPlan: () => of(plan),
            getClientDecision: () => of(null),
            getAgentPreparation: () => of(null),
            getLatestRiskEvaluation: () => of(null),
          },
        },
        {
          provide: ExecutionService,
          useValue: {
            list: () =>
              of([{ id: 'exec-1', tradePlanId: 'tp-1', tradePlanVersion: 1, status: 'FAILED' }]),
            getExecution: () => of({ id: 'exec-1', status: 'SUBMISSION_OUTCOME_UNKNOWN' }),
            reconcile: () => of({ id: 'exec-1', status: 'COMPLETED' }),
          },
        },
      ],
    });

    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-result-state"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="reconcile-button"]')).toBeTruthy();
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-polling-state"]'),
    ).toBeFalsy();
  });

  it.each(['PROPOSED', 'ACCEPTED', 'RISK_VALIDATED', 'READY_TO_EXECUTE', 'EXECUTED'] as const)(
    'says that an order may exist when the execution of a %s plan cannot be read',
    (status) => {
      configureMocks(of(fakePlan(status)));
      vi.spyOn(TestBed.inject(ExecutionService), 'list').mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 503 })),
      );
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();

      const page = fixture.nativeElement as HTMLElement;
      expect(page.querySelector('[data-testid="error-state"]')?.textContent).toContain(
        'Un ordre existe peut-être déjà pour ce plan.',
      );
      expect(page.querySelector('[data-testid="retry-load-button"]')).toBeTruthy();
      expect(page.querySelector('.btn-accept')).toBeFalsy();
    },
  );

  describe('when the address keeps an earlier version than the execution', () => {
    function open(
      status: string,
      executionStatus: string,
      executions = [{ id: 'exec-1', tradePlanId: 'tp-1', tradePlanVersion: 4 }],
    ) {
      configureMocks(of(fakePlan(status, 2)));
      const plans = TestBed.inject(TradePlanService);
      const getPlan = vi
        .spyOn(plans, 'getPlan')
        .mockImplementation((_, version) =>
          of(
            version === 4
              ? { ...fakePlan('READY_TO_EXECUTE', 4), quantity: 7 }
              : fakePlan(status, 2),
          ),
        );
      const service = TestBed.inject(ExecutionService);
      const calls = {
        getPlan,
        list: vi.fn(() => of(executions)),
        getExecution: vi.fn((id: string) => of({ id, status: executionStatus })),
        validate: vi.fn(),
        execute: vi.fn(),
        retry: vi.fn(),
        retryT1: vi.fn(),
        reconcile: vi.fn(),
      };
      const { getPlan: _, ...executionCalls } = calls;
      Object.assign(service, executionCalls);
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();
      return calls;
    }

    function element(testId: string): HTMLElement | null {
      return fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);
    }

    function expectNothingSent(calls: ReturnType<typeof open>): void {
      for (const call of [
        calls.validate,
        calls.execute,
        calls.retry,
        calls.retryT1,
        calls.reconcile,
      ]) {
        expect(call).not.toHaveBeenCalled();
      }
    }

    it.each(['PROPOSED', 'ACCEPTED', 'RISK_VALIDATED'])(
      'shows the unknown order of a %s version and offers the check with the broker',
      (status) => {
        const calls = open(status, 'SUBMISSION_OUTCOME_UNKNOWN');

        expect(element('execution-result-state')).toBeTruthy();
        expect(element('execution-result-state')?.textContent).toContain('7.0000');
        expect(element('reconcile-button')).toBeTruthy();
        expect(element('accept-and-evaluate-risk-button')).toBeFalsy();
        expectNothingSent(calls);
      },
    );

    it.each(['SUBMISSION_IN_PROGRESS', 'RECONCILIATION_IN_PROGRESS'])(
      'follows an order in the state %s without offering to send it',
      (status) => {
        vi.useFakeTimers();
        try {
          const calls = open('PROPOSED', status);
          expect(element('execution-polling-state')).toBeTruthy();
          expect(element('resume-authorized-execution-button')).toBeFalsy();

          calls.getExecution.mockReturnValue(of({ id: 'exec-1', status: 'COMPLETED' }));
          vi.advanceTimersByTime(2000);
          fixture.detectChanges();
          expect(element('execution-result-state')).toBeTruthy();
          expectNothingSent(calls);
        } finally {
          vi.useRealTimers();
        }
      },
    );

    it('shows the latest execution', () => {
      const calls = open('PROPOSED', 'COMPLETED', [
        { id: 'older', tradePlanId: 'tp-1', tradePlanVersion: 3 },
        { id: 'latest', tradePlanId: 'tp-1', tradePlanVersion: 4 },
      ]);
      expect(calls.getExecution).toHaveBeenCalledWith('latest');
    });

    it('ignores an earlier version and another plan', () => {
      const calls = open('ACCEPTED', 'COMPLETED', [
        { id: 'earlier', tradePlanId: 'tp-1', tradePlanVersion: 1 },
        { id: 'other', tradePlanId: 'tp-2', tradePlanVersion: 4 },
      ]);
      expect(calls.getExecution).not.toHaveBeenCalled();
      expect(element('accepted-state')).toBeTruthy();
    });

    it('finds the order after the service said that an execution exists', () => {
      const calls = open('ACCEPTED', 'COMPLETED', []);
      calls.list.mockReturnValue(of([{ id: 'exec-1', tradePlanId: 'tp-1', tradePlanVersion: 4 }]));
      fixture.componentInstance.view$.subscribe().unsubscribe();
      fixture.componentInstance.check(fakePlan('ACCEPTED', 2));
      fixture.detectChanges();
      expect(element('execution-result-state')).toBeTruthy();
      expectNothingSent(calls);
    });
  });

  it('says when the last risk evaluation and the agent decision cannot be read', () => {
    configureMocks(of(fakePlan('ACCEPTED')));
    const plans = TestBed.inject(TradePlanService);
    vi.spyOn(plans, 'getLatestRiskEvaluation').mockReturnValue(throwError(() => new Error('down')));
    vi.spyOn(plans, 'getClientDecision').mockReturnValue(throwError(() => new Error('down')));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    const page = fixture.nativeElement as HTMLElement;
    expect(page.querySelector('[data-testid="stored-risk-unavailable"]')).toBeTruthy();
    expect(page.querySelector('[data-testid="client-decision-unavailable"]')).toBeTruthy();
    expect(page.querySelector('[data-testid="evaluate-risk-button"]')).toBeTruthy();
  });

  it('reloads an executed plan with its authoritative execution result', () => {
    const plan = fakePlan('EXECUTED');
    const execution = {
      id: 'exec-1',
      tradePlanId: 'tp-1',
      tradePlanVersion: 1,
      status: 'COMPLETED',
      createdAt: '2026-10-07T10:00:00Z',
      updatedAt: '2026-10-07T10:01:00Z',
    };
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }) },
        {
          provide: TradePlanService,
          useValue: {
            getPlan: () => of(plan),
            getClientDecision: () => of(null),
            getAgentPreparation: () => of(null),
            getLatestRiskEvaluation: () => of(null),
          },
        },
        {
          provide: ExecutionService,
          useValue: {
            list: () => of([execution]),
            getExecution: () => of(execution),
          },
        },
      ],
    });

    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();

    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-result-state"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.querySelector('[data-testid="positions-link"]')).toBeTruthy();
  });

  it('guards retry commands while the request is in flight', () => {
    const retry = vi.fn(() => new Observable<unknown>(() => {}));
    const plan = fakePlan('READY_TO_EXECUTE');
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }) },
        {
          provide: TradePlanService,
          useValue: {
            getPlan: () => of(plan),
            getClientDecision: () => of(null),
            getAgentPreparation: () => of(null),
            getLatestRiskEvaluation: () => of(null),
          },
        },
        {
          provide: ExecutionService,
          useValue: {
            list: () =>
              of([{ id: 'exec-1', tradePlanId: 'tp-1', tradePlanVersion: 1, status: 'FAILED' }]),
            getExecution: () => of({ id: 'exec-1', status: 'FAILED' }),
            retry,
          },
        },
      ],
    });

    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="retry-button"]')?.click();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="retry-button"]')?.click();

    expect(retry).toHaveBeenCalledTimes(1);
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-submitting-state"]'),
    ).toBeTruthy();
  });

  it('renders a retryable message when loading fails with a conflict', () => {
    configureMocks(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'VERSION_CONFLICT',
              detail: 'Ce plan a changé. Rechargez-le.',
              nextStep: 'ACT_FIRST',
            },
          }),
      ),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="error-state"]')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('Ce plan a changé');
    expect(fixture.nativeElement.querySelector('[data-testid="retry-load-button"]')).toBeTruthy();
  });

  it('does not allow a second decision while the first decision is pending', () => {
    const decide = vi.fn(() => new Observable<TradePlanResponse>(() => {}));
    const tradePlanService = {
      getPlan: () => of(fakePlan('PROPOSED')),
      getClientDecision: () => of(null),
      getAgentPreparation: () => of(null),
      getLatestRiskEvaluation: () => of(null),
      decide,
      evaluateRisk: () => of(fakeRiskDecision('APPROVED')),
    };
    TestBed.configureTestingModule({
      imports: [PlanPage],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
        { provide: ActivatedRoute, useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }) },
        { provide: TradePlanService, useValue: tradePlanService },
        {
          provide: ExecutionService,
          useValue: {
            list: () => of([]),
            validate: () => of({ id: 'exec-1', status: 'COMPLETED' }),
            execute: () => of({}),
          },
        },
        { provide: MarketService, useValue: marketServiceMock },
      ],
    });
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="accept-and-evaluate-risk-button"]')?.click();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="accept-and-evaluate-risk-button"]')?.click();

    expect(decide).toHaveBeenCalledTimes(1);
    expect(fixture.nativeElement.querySelector('[data-testid="deciding-state"]')).toBeTruthy();
  });

  it('shows an error when the plan reference is invalid', () => {
    configureMocks(
      of(fakePlan('PROPOSED')),
      of(fakePlan('ACCEPTED')),
      of(fakeRiskDecision('APPROVED')),
      of({}),
      {},
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="error-state"]')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('La référence du plan n’est pas valide');
  });

  it('renders an error when accepting or rejecting a plan fails', () => {
    configureMocks(
      of(fakePlan('PROPOSED')),
      throwError(() => new Error('down')),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="accept-and-evaluate-risk-button"]')?.click();
    fixture.detectChanges();

    expect(fixture.nativeElement.querySelector('[data-testid="error-state"]')).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('La décision n’a pas pu être confirmée');
  });

  it('renders an error when risk evaluation fails or the plan has no account', () => {
    const planWithoutAccount = { ...fakePlan('ACCEPTED'), tradingAccountId: '' };
    configureMocks(of(planWithoutAccount));
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('pas de compte de trading');
  });

  it('renders an error when risk evaluation fails', () => {
    configureMocks(
      of(fakePlan('ACCEPTED')),
      of(fakePlan('ACCEPTED')),
      throwError(() => new Error('down')),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain(
      'L’évaluation du risque n’a pas pu être terminée',
    );
  });

  it('renders an error when execution validation fails', () => {
    configureMocks(
      of(fakePlan('ACCEPTED')),
      of(fakePlan('ACCEPTED')),
      of(fakeRiskDecision('APPROVED')),
      throwError(() => new Error('down')),
    );
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="execute-button"]')?.click();
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain('L’exécution n’a pas pu être préparée');
  });

  it('formats known and unknown execution statuses', () => {
    configureMocks();
    fixture = TestBed.createComponent(PlanPage);

    expect(fixture.componentInstance.statusLabel('COMPLETED')).toBe('Accepted by broker');
    expect(fixture.componentInstance.statusLabel('COMPLETED', 'FILLED')).toBe('Filled by broker');
    expect(fixture.componentInstance.statusLabel('FAILED')).toBe('Execution failed');
    expect(fixture.componentInstance.brokerOrderLabel('FILLED')).toBe('Filled');
    expect(fixture.componentInstance.brokerOrderLabel('CUSTOM')).toBe('CUSTOM');
    expect(fixture.componentInstance.brokerOrderLabel(null)).toBe('');
  });

  it('evaluates risk only after the account facts were refreshed', () => {
    const refreshed = new Subject<unknown>();
    accountServiceMock.refreshOldFacts.mockReturnValueOnce(refreshed);
    configureMocks(of(fakePlan('ACCEPTED')));
    const evaluateRisk = vi.spyOn(TestBed.inject(TradePlanService), 'evaluateRisk');
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();

    expect(accountServiceMock.refreshOldFacts).toHaveBeenLastCalledWith('acc-1');
    expect(
      fixture.nativeElement.querySelector('[data-testid="refreshing-account-state"]'),
    ).toBeTruthy();
    expect(evaluateRisk).not.toHaveBeenCalled();

    refreshed.next({ result: 'REFRESHED' });
    refreshed.complete();
    fixture.detectChanges();
    expect(evaluateRisk).toHaveBeenCalledTimes(1);
    expect(
      fixture.nativeElement.querySelector('[data-testid="execution-ready-state"]'),
    ).toBeTruthy();
  });

  it('does not execute when the account facts cannot be refreshed, and can try again', () => {
    configureMocks(of(fakePlan('ACCEPTED')));
    const validate = vi.spyOn(TestBed.inject(ExecutionService), 'validate');
    const execute = vi.spyOn(TestBed.inject(ExecutionService), 'execute');
    fixture = TestBed.createComponent(PlanPage);
    fixture.detectChanges();
    fixture.nativeElement.querySelector('[data-testid="evaluate-risk-button"]')?.click();
    fixture.detectChanges();
    accountServiceMock.refreshOldFacts.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'BROKER_AUTHORIZATION_REQUIRED',
              detail: 'L’autorisation cTrader a expiré. Reconnectez le compte.',
              nextStep: 'ACT_FIRST',
            },
          }),
      ),
    );
    fixture.nativeElement.querySelector('[data-testid="execute-button"]')?.click();
    fixture.detectChanges();

    expect(fixture.nativeElement.textContent).toContain(
      'Les données du compte sont trop anciennes. L’autorisation cTrader a expiré.',
    );
    expect(validate).not.toHaveBeenCalled();
    expect(execute).not.toHaveBeenCalled();

    fixture.componentInstance.view$
      .subscribe((view) => {
        if (view.status === 'error') fixture.componentInstance.retryCommand(view);
      })
      .unsubscribe();
    fixture.detectChanges();
    expect(execute).toHaveBeenCalledTimes(1);
  });

  describe('when the request that sends the order fails', () => {
    function submit(error: unknown): {
      validate: ReturnType<typeof vi.fn>;
      execute: ReturnType<typeof vi.fn>;
      getExecution: ReturnType<typeof vi.fn>;
    } {
      const validated = { id: 'exec-1', status: 'VALIDATED' };
      const executionService = {
        validate: vi.fn(() => of(validated)),
        execute: vi.fn(() => throwError(() => error)),
        getExecution: vi.fn(() => of(validated)),
        list: vi.fn(() => of([])),
      };
      TestBed.configureTestingModule({
        imports: [PlanPage],
        providers: [
          { provide: OpportunityService, useValue: opportunityServiceMock },
          { provide: AccountService, useValue: accountServiceMock },
          { provide: BrokerAccountService, useValue: brokerAccountServiceMock },
          {
            provide: ActivatedRoute,
            useValue: mockActivatedRoute({ planId: 'tp-1', version: '1' }),
          },
          {
            provide: TradePlanService,
            useValue: {
              getPlan: () => of(fakePlan('ACCEPTED')),
              getClientDecision: () => of(null),
              getAgentPreparation: () => of(null),
              getLatestRiskEvaluation: () => of(null),
              evaluateRisk: () => of(fakeRiskDecision('APPROVED')),
            },
          },
          { provide: ExecutionService, useValue: executionService },
          { provide: MarketService, useValue: marketServiceMock },
        ],
      });
      fixture = TestBed.createComponent(PlanPage);
      fixture.detectChanges();
      click('evaluate-risk-button');
      click('execute-button');
      return executionService;
    }

    function click(testId: string): void {
      fixture.nativeElement.querySelector(`[data-testid="${testId}"]`)?.click();
      fixture.detectChanges();
    }

    it.each([
      ['a timeout', new HttpErrorResponse({ status: 504 })],
      ['no connection', new HttpErrorResponse({ status: 0 })],
      ['a conflict without a reason', new HttpErrorResponse({ status: 409 })],
    ])('after %s, only offers to check the outcome', (_, error) => {
      const service = submit(error);

      expect(fixture.nativeElement.textContent).toContain('Résultat de l’ordre inconnu');
      expect(
        fixture.nativeElement.querySelectorAll('[data-testid="error-state"] button').length,
      ).toBe(1);
      click('retry-command-button');

      expect(service.getExecution).toHaveBeenCalledWith('exec-1');
      expect(service.execute).toHaveBeenCalledTimes(1);
      expect(service.validate).toHaveBeenCalledTimes(1);
      expect(fixture.nativeElement.textContent).toContain('Résultat de l’ordre inconnu');
      expect(fixture.nativeElement.textContent).toContain('chez le broker');
    });

    it('shows the recorded result once it is known', () => {
      const service = submit(new HttpErrorResponse({ status: 504 }));
      service.getExecution.mockReturnValue(of({ id: 'exec-1', status: 'COMPLETED' }));
      click('retry-command-button');

      expect(
        fixture.nativeElement.querySelector('[data-testid="execution-result-state"]'),
      ).toBeTruthy();
    });

    it('names a closed market and sends the same execution again on request', () => {
      const service = submit(
        new HttpErrorResponse({
          status: 409,
          error: {
            code: 'MARKET_CLOSED',
            detail: 'Le marché est fermé. Aucun ordre n’a été envoyé par cette demande.',
            nextStep: 'RETRY_LATER',
          },
        }),
      );

      expect(fixture.nativeElement.textContent).toContain('Aucun nouvel ordre envoyé');
      expect(fixture.nativeElement.textContent).toContain('Le marché est fermé.');
      expect(fixture.nativeElement.textContent).not.toContain('Ce plan a changé');
      click('retry-command-button');
      expect(service.validate).toHaveBeenCalledTimes(1);
      expect(service.execute).toHaveBeenLastCalledWith('exec-1');
      expect(service.execute).toHaveBeenCalledTimes(2);
    });
  });
});
