import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import {
  AccountRiskPolicyView,
  RiskProfileCatalogEntry,
} from '../../../../core/models/risk-profile.model';
import { BrokerAccountService } from '../../../../core/services/broker-account.service';
import { AccountRiskPolicy } from './account-risk-policy';

function policy(
  profileId: string,
  policyId: string,
  limits: Record<string, number>,
): RiskProfileCatalogEntry {
  return {
    profileId,
    semanticVersion: '1.0.0',
    policyId,
    policyVersion: '1.0.0',
    authority: 'PLATFORM',
    createdAt: '2026-12-28T00:00:00Z',
    provenance: 'test',
    rules: Object.entries(limits).map(([ruleId, maximumRatio]) => ({
      ruleId,
      ruleVersion: '1.0.0',
      category: 'ACCOUNT',
      severity: 'BLOCKING',
      priority: 1,
      maximumRatio,
    })),
  };
}

const standard = policy('standard', 'TRADING_OS_STANDARD_RISK', {
  MAX_POSITION_RISK: 0.01,
  MAX_EXPOSURE: 0.03,
  DAILY_DRAWDOWN: 0.03,
});
const cfd = policy('cfd', 'TRADING_OS_CFD_RISK', {
  MAX_POSITION_RISK: 0.01,
  MAX_EXPOSURE: 2,
  DAILY_DRAWDOWN: 0.03,
  MAX_TOTAL_DRAWDOWN: 0.1,
});

function view(current: RiskProfileCatalogEntry, changed = false): AccountRiskPolicyView {
  return {
    brokerAccountId: 'broker-1',
    assignedAt: '2026-12-27T14:55:00Z',
    current,
    changes: changed
      ? [
          {
            id: 'change-1',
            previous: { ...standard },
            next: { ...cfd },
            changedBy: 'ludo',
            reason: 'Limites adaptées aux CFD',
            changedAt: '2026-12-28T16:00:00Z',
          },
        ]
      : [],
  };
}

describe('AccountRiskPolicy', () => {
  let fixture: ComponentFixture<AccountRiskPolicy>;
  const service = {
    accountRiskPolicy: vi.fn(),
    eligibleRiskProfiles: vi.fn(),
    changeAccountRiskPolicy: vi.fn(),
  };

  beforeEach(async () => {
    vi.resetAllMocks();
    service.accountRiskPolicy.mockReturnValue(of(view(standard)));
    service.eligibleRiskProfiles.mockReturnValue(of([cfd, standard]));
    service.changeAccountRiskPolicy.mockReturnValue(of(view(cfd, true)));
    await TestBed.configureTestingModule({
      imports: [AccountRiskPolicy],
      providers: [{ provide: BrokerAccountService, useValue: service }],
    }).compileComponents();
    fixture = TestBed.createComponent(AccountRiskPolicy);
    fixture.componentRef.setInput('brokerAccountId', 'broker-1');
    await settle();
  });

  async function settle(): Promise<void> {
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  function find<T extends HTMLElement>(testId: string): T | null {
    return fixture.nativeElement.querySelector(`[data-testid="${testId}"]`);
  }

  async function fill(testId: string, value: string, event: string): Promise<void> {
    const field = find<HTMLInputElement>(testId)!;
    field.value = value;
    field.dispatchEvent(new Event(event));
    await settle();
  }

  async function openAndFill(): Promise<void> {
    find('change-risk-policy-button')!.click();
    await settle();
    await fill('new-risk-policy-select', 'cfd::1.0.0', 'change');
    await fill('risk-policy-reason', ' Limites adaptées aux CFD ', 'input');
  }

  it('shows the current policy and says when a limit is missing', () => {
    expect(find('current-risk-policy')!.textContent).toContain('TRADING_OS_STANDARD_RISK');
    const limits = [...find('current-risk-limits')!.querySelectorAll('dd')].map((limit) =>
      limit.textContent.replace(/\s/g, ' ').trim(),
    );
    expect(limits).toEqual(['1 %', '3 %', 'Aucune limite', '3 %']);
  });

  it('compares the limits before the confirmation and sends nothing by itself', async () => {
    await openAndFill();

    const comparison = find('risk-policy-comparison')!;
    expect(comparison.textContent).toMatch(/200\s%/);
    expect(comparison.querySelectorAll('tr.changed')).toHaveLength(2);
    expect(find('new-risk-policy-select')!.textContent).not.toContain('TRADING_OS_STANDARD_RISK');
    expect(service.changeAccountRiskPolicy).not.toHaveBeenCalled();
  });

  it('needs a policy and a reason', async () => {
    find('change-risk-policy-button')!.click();
    await settle();
    const confirm = () => find<HTMLButtonElement>('confirm-risk-policy-button')!;
    expect(confirm().disabled).toBe(true);
    await fill('new-risk-policy-select', 'cfd::1.0.0', 'change');
    expect(confirm().disabled).toBe(true);
    await fill('risk-policy-reason', '   ', 'input');
    expect(confirm().disabled).toBe(true);
    await fill('risk-policy-reason', 'CFD', 'input');
    expect(confirm().disabled).toBe(false);
  });

  it('sends the policy that was displayed and then shows the stored one', async () => {
    await openAndFill();
    service.accountRiskPolicy.mockReturnValue(of(view(cfd, true)));
    find('confirm-risk-policy-button')!.click();
    await settle();

    expect(service.changeAccountRiskPolicy).toHaveBeenCalledExactlyOnceWith('broker-1', {
      expectedCurrent: { profileId: 'standard', semanticVersion: '1.0.0' },
      newPolicy: { profileId: 'cfd', semanticVersion: '1.0.0' },
      reason: 'Limites adaptées aux CFD',
    });
    expect(find('current-risk-policy')!.textContent).toContain('TRADING_OS_CFD_RISK');
    expect(find('risk-policy-feedback')!.textContent).toContain('a été changée');
    expect(find('risk-policy-history')!.textContent).toContain('ludo');
  });

  it('explains a refusal and reads the policy again', async () => {
    await openAndFill();
    service.changeAccountRiskPolicy.mockReturnValue(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: {
              code: 'RISK_POLICY_SET_BY_CHALLENGE',
              detail: 'Un challenge en cours fixe déjà ces limites.',
              nextStep: 'ACT_FIRST',
            },
          }),
      ),
    );
    find('confirm-risk-policy-button')!.click();
    await settle();

    expect(find('risk-policy-feedback')!.textContent).toContain('Un challenge en cours');
    expect(find('current-risk-policy')!.textContent).toContain('TRADING_OS_STANDARD_RISK');
    expect(service.accountRiskPolicy).toHaveBeenCalledTimes(2);
  });

  it('says when the policy cannot be read', async () => {
    service.accountRiskPolicy.mockReturnValue(throwError(() => new Error('down')));
    fixture.componentRef.setInput('brokerAccountId', 'broker-2');
    await settle();
    expect(find('risk-policy-error')).not.toBeNull();
    expect(find('change-risk-policy-button')).toBeNull();
  });
});
