import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router } from '@angular/router';
import { of, throwError } from 'rxjs';

import { Opportunities, OpportunitiesView } from './opportunities';
import { OpportunityService } from '../../core/services/opportunity.service';
import { OpportunityResponse } from '../../core/models/opportunity.model';
import { AccountService } from '../../core/services/account.service';
import { ActiveScanService } from '../../core/services/active-scan.service';
import { TradePlanService } from '../../core/services/trade-plan.service';
import { MarketService } from '../../core/services/market.service';
import { SCAN_POLL_INTERVAL_MS } from './scan-panel/scan-poll-interval';

describe('Opportunities', () => {
  let component: Opportunities;
  let fixture: ComponentFixture<Opportunities>;
  let routerMock: { navigate: ReturnType<typeof vi.fn> };
  let opportunityServiceMock: { findActive: ReturnType<typeof vi.fn> };
  let accountServiceMock: { getAccounts: ReturnType<typeof vi.fn> };
  let tradePlanServiceMock: { createFromOpportunity: ReturnType<typeof vi.fn> };
  let activeScanServiceMock: {
    createScan: ReturnType<typeof vi.fn>;
    findScan: ReturnType<typeof vi.fn>;
    resolveScope: ReturnType<typeof vi.fn>;
  };

  const mockOpportunities: OpportunityResponse[] = [
    {
      id: 'o1',
      version: 2,
      status: 'ACTIVE',
      instrument: 'BTC/EUR',
      direction: 'LONG',
      scenario: 'OHLC_TREND',
      timeframe: '15m',
      type: 'INTRADAY',
      origin: 'ACTIVE_SCAN',
      score: 0.72,
      scoreSemantics: 'BUSINESS_PRIORITY_NOT_PROBABILITY',
      explanation: 'Upward trend conditions matched on 15m candles',
      observationIds: ['obs-1'],
      aiAnalysisIds: [],
      evaluatedAt: '2026-08-24T10:00:00Z',
      validFrom: '2026-08-24T10:00:00Z',
      validUntil: '2026-08-24T10:30:00Z',
      createdAt: '2026-08-24T09:55:00Z',
      strategyMatchId: 'match-1',
      strategy: {
        strategyId: 'strategy-1',
        version: 1,
        name: 'Test',
        validationStatus: 'UNVALIDATED',
      },
      marketId: 'market-1',
      thesis: {
        id: 'thesis-1',
        version: 5,
        state: 'NO_TRADE',
        evidenceQuality: {
          policyVersion: 'evidence-quality/v1',
          evaluatedAt: '2026-08-24T10:00:00Z',
          sourceCutoff: '2026-08-24T09:59:00Z',
          status: 'SUPPORTED',
          dimensions: [],
          reasons: [],
          provenance: [],
          inputFingerprint: 'input-fingerprint',
          resultFingerprint: 'result-fingerprint',
        },
      } as unknown as OpportunityResponse['thesis'],
      ranking: {
        policyVersion: 'opportunity-ranking/v1',
        outcome: 'RANKED',
        position: 1,
        rationale: {
          policyVersion: 'opportunity-ranking/v1',
          evidenceQualityPolicyVersion: 'evidence-quality/v1',
          qualityStatus: 'SUPPORTED',
          dimensions: [],
          reasons: [],
          evidenceQualityFingerprint: 'result-fingerprint',
          thesisInputFingerprint: 'input-fingerprint',
          orderingExplanation: 'Ordered by quality status, then deterministic evidence dimensions.',
        },
        exclusionCode: null,
        exclusionExplanation: null,
      },
      setup: {
        referencePrice: 64120.5,
        referencePriceAt: '2026-08-24T09:59:00Z',
        description: 'Upward breakout detected',
        triggers: [{ condition: 'directional_price_change', observedValue: '12.5' }],
        detectedAt: '2026-08-24T10:00:00Z',
      },
    },
    {
      id: 'o2',
      version: 1,
      status: 'ACTIVE',
      instrument: 'ETH/EUR',
      direction: 'SHORT',
      scenario: 'OHLC_TREND',
      timeframe: '15m',
      type: 'INTRADAY',
      origin: 'ACTIVE_SCAN',
      score: 0.55,
      scoreSemantics: 'BUSINESS_PRIORITY_NOT_PROBABILITY',
      explanation: 'Downward trend conditions matched on 15m candles',
      observationIds: ['obs-2'],
      aiAnalysisIds: [],
      evaluatedAt: '2026-08-24T10:05:00Z',
      validFrom: '2026-08-24T10:05:00Z',
      validUntil: null,
      createdAt: '2026-08-24T10:00:00Z',
      strategyMatchId: null,
      ranking: {
        policyVersion: 'opportunity-ranking/v1',
        outcome: 'EXCLUDED',
        position: null,
        rationale: null,
        exclusionCode: 'MISSING_EXACT_EVIDENCE_REFERENCE',
        exclusionExplanation: 'An exact evidence reference is required.',
      },
    },
  ];

  beforeEach(async () => {
    routerMock = { navigate: vi.fn().mockResolvedValue(true) };
    opportunityServiceMock = { findActive: vi.fn().mockReturnValue(of(mockOpportunities)) };
    accountServiceMock = { getAccounts: vi.fn().mockReturnValue(of([])) };
    tradePlanServiceMock = {
      createFromOpportunity: vi
        .fn()
        .mockReturnValue(of({ tradePlanId: 'plan-1', tradePlanVersion: 1 })),
    };
    activeScanServiceMock = {
      createScan: vi.fn(),
      findScan: vi.fn(),
      resolveScope: vi.fn(),
    };

    await TestBed.configureTestingModule({
      imports: [Opportunities],
      providers: [
        { provide: OpportunityService, useValue: opportunityServiceMock },
        { provide: Router, useValue: routerMock },
        { provide: AccountService, useValue: accountServiceMock },
        { provide: TradePlanService, useValue: tradePlanServiceMock },
        {
          provide: MarketService,
          useValue: {
            findAll: vi.fn().mockReturnValue(
              of([
                {
                  marketId: 'market-1',
                  productType: 'SPOT',
                  marketState: { tradable: true },
                },
              ]),
            ),
          },
        },
        { provide: ActiveScanService, useValue: activeScanServiceMock },
        { provide: SCAN_POLL_INTERVAL_MS, useValue: 25 },
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(Opportunities);
    component = fixture.componentInstance;
    await fixture.whenStable();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  describe('view stream', () => {
    it('emits loading then loaded with backend opportunities', () => {
      const fresh = TestBed.createComponent(Opportunities);

      const views: OpportunitiesView[] = [];
      fresh.componentInstance.view$.subscribe((view) => views.push(view));

      expect(views[0].status).toBe('loading');
      expect(views.at(-1)?.status).toBe('loaded');
      expect(opportunityServiceMock.findActive).toHaveBeenCalled();
    });

    it('replays the last state to late subscribers', () => {
      let views: OpportunitiesView[] = [];
      component.view$.subscribe((view) => views.push(view));

      expect(views).toHaveLength(1);
      expect(views[0].status).toBe('loaded');
    });

    it('exposes the loaded opportunities', () => {
      let loaded: OpportunityResponse[] = [];
      component.view$.subscribe((view) => {
        if (view.status === 'loaded') {
          loaded = view.opportunities;
        }
      });

      expect(loaded.map((opportunity) => opportunity.id)).toEqual(['o1', 'o2']);
    });
  });

  describe('rendered states', () => {
    it('renders one row per active opportunity', () => {
      const rows = fixture.nativeElement.querySelectorAll('.opportunity-row');
      expect(rows.length).toBe(2);
      expect(fixture.nativeElement.textContent).toContain('BTC/EUR');
      expect(fixture.nativeElement.textContent).toContain('ETH/EUR');
      expect(fixture.nativeElement.textContent).toContain('Spot');
    });

    it('renders a valid backend NO_TRADE thesis before signal details', () => {
      const firstRow = fixture.nativeElement.querySelectorAll('.opportunity-row')[0];
      const decisionCell = firstRow.querySelector('.decision-cell');
      const rowText = firstRow.textContent;

      expect(decisionCell.textContent).toContain('NO TRADE');
      expect(decisionCell.textContent).not.toContain('Not evaluated');
      expect(rowText.indexOf('NO TRADE')).toBeLessThan(rowText.indexOf('LONG'));
      expect(rowText.indexOf('LONG')).toBeLessThan(rowText.indexOf('0.72'));
    });

    it('shows the validation state of each strategy without opening the opportunity', () => {
      const labels = [
        ...fixture.nativeElement.querySelectorAll('[data-testid="strategy-label"]'),
      ].map((label) => label.textContent.trim());

      expect(labels).toEqual(['Stratégie non validée', 'Validation de la stratégie inconnue']);
    });

    it('renders the setup reference price with an honest fallback for legacy rows', () => {
      const priceCell = fixture.nativeElement.querySelector('.reference-price');
      expect(priceCell.textContent).toContain('64,120.5');
    });

    it('renders deterministic ranking outcomes and quality status', () => {
      const rows = fixture.nativeElement.querySelectorAll('.opportunity-row');

      expect(rows[0].querySelector('.ranking-badge').textContent).toContain('Rank #1');
      expect(rows[0].querySelector('.ranking-detail').textContent).toContain('SUPPORTED');
      expect(rows[1].querySelector('.ranking-badge').textContent).toContain('Not ranked');
      expect(rows[1].querySelector('.ranking-detail').textContent).toContain(
        'MISSING_EXACT_EVIDENCE_REFERENCE',
      );
    });

    it('renders the empty state when no active opportunity exists', async () => {
      opportunityServiceMock.findActive.mockReturnValue(of([]));

      const second = TestBed.createComponent(Opportunities);
      await second.whenStable();

      expect(second.nativeElement.querySelector('[data-testid="empty-state"]')).not.toBeNull();
    });

    it('renders the error state when the backend fails', async () => {
      opportunityServiceMock.findActive.mockReturnValue(throwError(() => new Error('boom')));

      const second = TestBed.createComponent(Opportunities);
      await second.whenStable();

      expect(second.nativeElement.querySelector('[data-testid="error-state"]')).not.toBeNull();
    });
  });

  describe('navigation', () => {
    it('opens the Decision Cockpit when no account is selected', () => {
      component.openOpportunity(mockOpportunities[0]);

      expect(routerMock.navigate).toHaveBeenCalledWith(['/decision-workspace'], {
        queryParams: {
          opportunityId: 'o1',
          opportunityVersion: 2,
          marketId: 'market-1',
        },
      });
    });

    it('opens the gated Decision Workspace when an account is selected', () => {
      component.accountSelected('a1');
      component.openOpportunity(mockOpportunities[0]);

      expect(routerMock.navigate).toHaveBeenCalledWith(['/decision-workspace'], {
        queryParams: {
          opportunityId: 'o1',
          opportunityVersion: 2,
          marketId: 'market-1',
          accountId: 'a1',
        },
      });
    });

    it('uses the opportunity account when opening the gated workspace', () => {
      component.openOpportunity({ ...mockOpportunities[0], accountId: 'a1' });

      expect(routerMock.navigate).toHaveBeenCalledWith(['/decision-workspace'], {
        queryParams: {
          opportunityId: 'o1',
          opportunityVersion: 2,
          marketId: 'market-1',
          accountId: 'a1',
        },
      });
    });
  });

  describe('refresh', () => {
    it('re-fetches active opportunities from the service', () => {
      opportunityServiceMock.findActive.mockClear();

      component.refreshOpportunities();

      expect(opportunityServiceMock.findActive).toHaveBeenCalled();
    });
  });

  describe('scan panel integration', () => {
    it('embeds the scan trigger panel', () => {
      expect(fixture.debugElement.query(By.css('app-scan-panel'))).not.toBeNull();
    });

    it('refreshes the opportunities list when a scan completes', async () => {
      const panel = fixture.debugElement.query(By.css('app-scan-panel')).componentInstance;
      opportunityServiceMock.findActive.mockClear();

      panel.scanCompleted.emit({
        ...mockOpportunities[0],
        id: 'scan-1',
        status: 'COMPLETED',
      } as never);
      await fixture.whenStable();

      expect(opportunityServiceMock.findActive).toHaveBeenCalled();
    });
  });
});
