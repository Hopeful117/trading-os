import { ComponentFixture, TestBed } from '@angular/core/testing';
import { AccountCard } from './account-card';

describe('AccountCard', () => {
  let component: AccountCard;
  let fixture: ComponentFixture<AccountCard>;

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AccountCard],
    }).compileComponents();

    fixture = TestBed.createComponent(AccountCard);
    component = fixture.componentInstance;
    component.account = {
      accountId: 'account-1',
      name: 'Test account',
      baseCurrency: 'EUR',
      balances: { balances: {} },
      equity: 0,
      peakEquity: 0,
      rulesId: 'rules-1',
      userId: 'user-1',
    };
    await fixture.whenStable();
  });

  it('should create', () => {
    expect(component).toBeTruthy();
  });

  it('does not show technical profile identifiers', async () => {
    const profileFixture = TestBed.createComponent(AccountCard);
    profileFixture.componentInstance.account = {
      ...component.account,
      riskProfileId: 'risk-profile-1',
      riskProfileSemanticVersion: '1.0.0',
      tradePlanningProfileId: 'planning-profile-1',
      tradePlanningProfileVersion: 1,
    };

    profileFixture.detectChanges();

    expect(profileFixture.nativeElement.textContent).not.toContain('risk-profile-1');
    expect(profileFixture.nativeElement.textContent).not.toContain('planning-profile-1');
  });

  it('should return entries when balances exist', () => {
    component.account = {
      ...component.account,
      balances: { balances: { BTC: 1.5, EUR: 2500 } },
    };

    const result = component.balances;

    expect(result.length).toBe(2);
    expect(result).toEqual([
      { asset: 'BTC', amount: 1.5 },
      { asset: 'EUR', amount: 2500 },
    ]);
  });

  it('should return empty when balances object has no entries', () => {
    component.account = {
      ...component.account,
      balances: { balances: {} },
    };

    expect(component.balances).toEqual([]);
  });

  it('should return empty when account is absent', () => {
    component.account = undefined as unknown as typeof component.account;

    expect(component.balances).toEqual([]);
  });

  it('renders unavailable financial facts without converting them to zero', () => {
    const unavailableFixture = TestBed.createComponent(AccountCard);
    unavailableFixture.componentInstance.account = {
      ...component.account,
      equity: null,
      snapshotCompleteness: 'INCOMPLETE',
      snapshotFreshness: 'FRESH',
      synchronizationStatus: 'ACCOUNT_SYNCHRONIZED',
      financialDataStatus: 'FINANCIAL_DATA_PARTIAL',
      riskEvidenceStatus: 'RISK_EVIDENCE_INCOMPLETE',
      tradingReadinessStatus: 'TRADING_NOT_AUTHORIZED',
      positionAvailability: 'AVAILABLE_EMPTY',
      orderAvailability: 'AVAILABLE_EMPTY',
      dealAvailability: 'UNAVAILABLE_OR_ABSENT',
      synchronizationReasons: ['EQUITY_UNAVAILABLE'],
    };

    unavailableFixture.detectChanges();

    const text = unavailableFixture.nativeElement.textContent;
    expect(text).toContain('Non fournis par le broker');
    expect(text).toContain('Non fourni');
    expect(text).toContain('Non disponible');
    expect(text).not.toMatch(/[A-Z]+_[A-Z]+/);
  });

  it('never shows an estimated equity as the equity', () => {
    const estimated = TestBed.createComponent(AccountCard);
    estimated.componentInstance.account = {
      ...component.account,
      equity: null,
      derivedEquityCandidate: 98765,
    };
    estimated.detectChanges();

    expect(estimated.nativeElement.textContent).not.toMatch(/98\s765/);
    expect(estimated.nativeElement.textContent).toContain('Non disponibles');
  });

  it('formats amounts and shows an unknown availability as unknown', () => {
    const formatted = TestBed.createComponent(AccountCard);
    formatted.componentInstance.account = {
      ...component.account,
      balances: { balances: { EUR: 1250.4, XBT: 0.02150001 } },
      equity: 0,
      positionAvailability: 'SOMETHING_NEW',
    };
    formatted.detectChanges();

    const text = formatted.nativeElement.textContent;
    expect(text).toMatch(/1\s250,40/);
    expect(text).toContain('0,02150001');
    expect(text).toContain('0,00 EUR');
    expect(text).toContain('Inconnu');
    expect(text).not.toContain('SOMETHING_NEW');
  });

  it('should convert string amounts to numbers', () => {
    component.account = {
      ...component.account,
      balances: { balances: { ETH: '2.5' as unknown as number } },
    };

    const result = component.balances;

    expect(result[0].amount).toBe(2.5);
    expect(typeof result[0].amount).toBe('number');
  });

  it('should correctly map asset names', () => {
    component.account = {
      ...component.account,
      balances: { balances: { SOL: 10, USD: 500 } },
    };

    const assets = component.balances.map((b) => b.asset);

    expect(assets).toEqual(['SOL', 'USD']);
  });
});
