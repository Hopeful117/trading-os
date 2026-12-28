import { Component, Input } from '@angular/core';
import { Account } from '../../../../core/models/account.model';
import { availabilityLabel, formatAmount, hasEquity } from '../../account-labels';

/** Balance and activity of an account, as two cells of the account panel. */
@Component({
  selector: 'app-account-card',
  templateUrl: './account-card.html',
  styleUrl: './account-card.scss',
})
export class AccountCard {
  @Input()
  account!: Account;

  @Input()
  paper = false;

  readonly availability = availabilityLabel;

  get balances(): { asset: string; amount: number }[] {
    if (!this.account?.balances?.balances) {
      return [];
    }

    return Object.entries(this.account.balances.balances).map(([asset, amount]) => ({
      asset,
      amount: Number(amount),
    }));
  }

  get equity(): string | null {
    return hasEquity(this.account)
      ? this.format(this.account.equity, this.account.baseCurrency)
      : null;
  }

  get missingEquity(): string {
    return this.account.synchronizationReasons?.includes('EQUITY_UNAVAILABLE')
      ? 'Non fournis par le broker'
      : 'Non disponibles';
  }

  format(amount: number, asset: string): string {
    return formatAmount(amount, asset, this.account.baseCurrency);
  }
}
