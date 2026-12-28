import { TestBed } from '@angular/core/testing';
import { Account } from '../../../../core/models/account.model';
import { AccountDiagnostics } from './account-diagnostics';

describe('AccountDiagnostics', () => {
  async function render(account: Partial<Account>): Promise<string> {
    const fixture = TestBed.createComponent(AccountDiagnostics);
    fixture.componentRef.setInput('account', { baseCurrency: 'USD', ...account });
    await fixture.whenStable();
    return fixture.nativeElement.textContent;
  }

  it('keeps the received codes and names the missing data', async () => {
    const text = await render({
      snapshotCompleteness: 'INCOMPLETE',
      riskEvidenceStatus: 'RISK_EVIDENCE_INCOMPLETE',
      dealAvailability: 'UNAVAILABLE_OR_ABSENT',
      synchronizationReasons: ['EQUITY_UNAVAILABLE', 'SOMETHING_NEW'],
    });

    expect(text).toContain('INCOMPLETE');
    expect(text).toContain('RISK_EVIDENCE_INCOMPLETE');
    expect(text).toContain('TRADING_NOT_AUTHORIZED');
    expect(text).toContain('UNAVAILABLE_OR_ABSENT');
    expect(text).toMatch(/capitaux propres\s+\(EQUITY_UNAVAILABLE\)/);
    expect(text.match(/SOMETHING_NEW/g)).toHaveLength(1);
  });

  it('shows an estimated equity with its validation state', async () => {
    const text = await render({
      derivedEquityCandidate: 98765,
      derivedEquityValidationStatus: 'NOT_VALIDATED',
    });

    expect(text).toMatch(/98\s765,00 USD/);
    expect(text).toContain('NOT_VALIDATED');
  });
});
