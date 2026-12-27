import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter, Router } from '@angular/router';
import { of } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { CTRADER_PROVIDER_REGISTRATION_REFERENCE } from '../../../core/models/broker-account.model';
import { AccountService } from '../../../core/services/account.service';
import { BrokerAccountService } from '../../../core/services/broker-account.service';
import { MarketService } from '../../../core/services/market.service';
import { TradePlanService } from '../../../core/services/trade-plan.service';
import { ManualTradePage } from './manual-trade-page';

const accounts = [
  {
    accountId: 'paper-account',
    brokerAccountId: 'paper-broker',
    name: 'Paper account',
    baseCurrency: 'USD',
    balances: { balances: {} },
    equity: 10_000,
    peakEquity: 10_000,
    rulesId: 'rules',
    userId: 'user',
    tradePlanningProfileId: 'profile',
    tradePlanningProfileVersion: 1,
  },
];

const brokerAccounts = [
  {
    id: 'paper-broker',
    provider: 'KRAKEN' as const,
    executionMode: 'PAPER' as const,
    displayName: 'Paper',
    externalAccountId: null,
    connectionStatus: 'CONNECTED' as const,
    lastValidatedAt: null,
    lastSynchronizedAt: null,
    createdAt: '2026-01-01T00:00:00Z',
    updatedAt: '2026-01-01T00:00:00Z',
  },
];

const markets = [
  {
    marketId: 'market-1',
    provider: 'KRAKEN',
    symbol: 'BTC/USD',
    identityResolved: true,
    baseAsset: 'BTC',
    quoteAsset: 'USD',
    marketState: { tradingStatus: 'OPEN', tradable: true, closureReason: '', lastUpdated: '' },
    marketConstraints: {
      minimumOrderSize: 0.0001,
      minimumCost: 1,
      tickSize: 0.01,
      quantityPrecision: 8,
      pricePrecision: 2,
    },
  },
];

describe('ManualTradePage', () => {
  let fixture: ComponentFixture<ManualTradePage>;
  let createManual: ReturnType<typeof vi.fn>;

  beforeEach(async () => {
    createManual = vi.fn(() => of({ tradePlanId: 'plan-1', tradePlanVersion: 1 }));
    await TestBed.configureTestingModule({
      imports: [ManualTradePage],
      providers: [
        provideRouter([{ path: '**', redirectTo: '' }]),
        { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({})) } },
        { provide: AccountService, useValue: { getAccounts: () => of(accounts) } },
        { provide: BrokerAccountService, useValue: { list: () => of(brokerAccounts) } },
        { provide: MarketService, useValue: { findAll: () => of(markets) } },
        { provide: TradePlanService, useValue: { createManual } },
      ],
    }).compileComponents();
    fixture = TestBed.createComponent(ManualTradePage);
    fixture.detectChanges();
  });

  it('shows the manual form with the ready PAPER account and market', () => {
    expect(
      fixture.nativeElement.querySelector('[data-testid="manual-account-select"]'),
    ).toBeTruthy();
    expect(fixture.nativeElement.textContent).toContain('BTC/USD');
    expect(fixture.nativeElement.textContent).toContain('Paper account');
  });

  it('prefills the account and market passed by the decision workspace', async () => {
    TestBed.resetTestingModule();
    await TestBed.configureTestingModule({
      imports: [ManualTradePage],
      providers: [
        provideRouter([{ path: '**', redirectTo: '' }]),
        {
          provide: ActivatedRoute,
          useValue: {
            queryParamMap: of(
              convertToParamMap({ accountId: 'paper-account', marketId: 'market-1' }),
            ),
          },
        },
        { provide: AccountService, useValue: { getAccounts: () => of(accounts) } },
        { provide: BrokerAccountService, useValue: { list: () => of(brokerAccounts) } },
        { provide: MarketService, useValue: { findAll: () => of(markets) } },
        { provide: TradePlanService, useValue: { createManual } },
      ],
    }).compileComponents();

    const contextFixture = TestBed.createComponent(ManualTradePage);
    contextFixture.detectChanges();
    await contextFixture.whenStable();

    expect(contextFixture.componentInstance.selectionForm.controls.accountId.value).toBe(
      'paper-account',
    );
    expect(contextFixture.componentInstance.selectionForm.controls.marketId.value).toBe('market-1');
  });

  describe('with connected broker accounts', () => {
    const setup = async (
      brokerOverrides: Partial<{ provider: string; connectionStatus: string }> = {},
      accountOverrides: Partial<{ tradePlanningProfileId: string | null }> = {},
    ) => {
      TestBed.resetTestingModule();
      const broker = {
        ...brokerAccounts[0],
        id: 'ftmo-broker',
        provider: CTRADER_PROVIDER_REGISTRATION_REFERENCE,
        executionMode: 'LIVE',
        externalAccountId: '123456',
        ...brokerOverrides,
      };
      const account = {
        ...accounts[0],
        accountId: 'ftmo-account',
        brokerAccountId: 'ftmo-broker',
        name: 'FTMO account',
        ...accountOverrides,
      };
      const cTraderMarket = {
        ...markets[0],
        marketId: 'ctrader-eurusd',
        provider: 'CTRADER',
        productType: 'CFD',
        symbol: 'EUR/USD',
      };
      const obsoleteMarket = {
        ...cTraderMarket,
        marketId: 'ctrader-eurusd-obsolete',
        productType: 'SPOT',
      };
      await TestBed.configureTestingModule({
        imports: [ManualTradePage],
        providers: [
          provideRouter([{ path: '**', redirectTo: '' }]),
          { provide: ActivatedRoute, useValue: { queryParamMap: of(convertToParamMap({})) } },
          { provide: AccountService, useValue: { getAccounts: () => of([...accounts, account]) } },
          {
            provide: BrokerAccountService,
            useValue: { list: () => of([...brokerAccounts, broker]) },
          },
          {
            provide: MarketService,
            useValue: { findAll: () => of([...markets, obsoleteMarket, cTraderMarket]) },
          },
          { provide: TradePlanService, useValue: { createManual } },
        ],
      }).compileComponents();
      const pageFixture = TestBed.createComponent(ManualTradePage);
      pageFixture.detectChanges();
      return pageFixture;
    };

    const select = (page: ComponentFixture<ManualTradePage>, testId: string, value: string) => {
      const element: HTMLSelectElement = page.nativeElement.querySelector(
        `[data-testid="${testId}"]`,
      );
      element.value = value;
      element.dispatchEvent(new Event('change'));
      page.detectChanges();
    };

    const options = (page: ComponentFixture<ManualTradePage>, testId: string): string[] =>
      Array.from<HTMLOptionElement>(
        page.nativeElement.querySelectorAll(`[data-testid="${testId}"] option`),
      ).map((option) => option.value);

    it('opens the ticket for a connected cTrader account and warns that orders reach the broker', async () => {
      const page = await setup();
      select(page, 'manual-account-select', 'ftmo-account');
      select(page, 'manual-market-select', 'ctrader-eurusd');

      expect(
        page.nativeElement.querySelector('[data-testid="manual-broker-account-warning"]')
          .textContent,
      ).toContain('123456');
      expect(page.nativeElement.querySelector('[data-testid="manual-trade-ticket"]')).toBeTruthy();
    });

    it('offers only the cTrader CFD for a cTrader account', async () => {
      const page = await setup();
      select(page, 'manual-account-select', 'ftmo-account');

      expect(options(page, 'manual-market-select')).toEqual(['', 'ctrader-eurusd']);
    });

    it('shows no broker warning for a PAPER account', async () => {
      const page = await setup();
      select(page, 'manual-account-select', 'paper-account');

      expect(
        page.nativeElement.querySelector('[data-testid="manual-broker-account-warning"]'),
      ).toBeNull();
      expect(options(page, 'manual-market-select')).toEqual([
        '',
        'market-1',
        'ctrader-eurusd-obsolete',
        'ctrader-eurusd',
      ]);
    });

    it.each([
      ['a Kraken LIVE account', { provider: 'KRAKEN' }, {}],
      ['a disconnected cTrader account', { connectionStatus: 'DISCONNECTED' }, {}],
      ['a cTrader account without a planning profile', {}, { tradePlanningProfileId: null }],
    ])('does not list %s', async (_label, broker, account) => {
      const page = await setup(broker, account);

      expect(options(page, 'manual-account-select')).toEqual(['', 'paper-account']);
    });
  });
});
