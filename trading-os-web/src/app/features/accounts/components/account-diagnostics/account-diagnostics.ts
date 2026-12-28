import { Component, computed, input } from '@angular/core';
import { Account } from '../../../../core/models/account.model';
import { formatAmount, missingDataLabel } from '../../account-labels';

/** Values received from the services, kept as they are for a diagnostic. */
@Component({
  selector: 'app-account-diagnostics',
  templateUrl: './account-diagnostics.html',
  styleUrl: './account-diagnostics.scss',
})
export class AccountDiagnostics {
  readonly account = input.required<Account>();

  readonly missingData = computed(() =>
    (this.account().synchronizationReasons ?? []).map((reason) => ({
      reason,
      label: missingDataLabel(reason),
    })),
  );

  readonly derivedEquity = computed(() => {
    const { derivedEquityCandidate: amount, derivedEquityCurrency, baseCurrency } = this.account();
    if (amount === null || amount === undefined) return null;
    const currency = derivedEquityCurrency ?? baseCurrency;
    return `${formatAmount(amount, currency, currency)} ${currency}`;
  });
}
