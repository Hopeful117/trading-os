import { AsyncPipe } from '@angular/common';
import { Component, inject } from '@angular/core';
import { FormControl, FormGroup, ReactiveFormsModule } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { combineLatest, Observable, catchError, map, of, shareReplay, startWith } from 'rxjs';

import { Account } from '../../../core/models/account.model';
import {
  BrokerAccount,
  CTRADER_PROVIDER_REGISTRATION_REFERENCE,
} from '../../../core/models/broker-account.model';
import { MarketResponse } from '../../../core/models/market-response';
import { AccountService } from '../../../core/services/account.service';
import { BrokerAccountService } from '../../../core/services/broker-account.service';
import { MarketService } from '../../../core/services/market.service';
import { tradeFlowErrorMessage } from '../../../core/utils/trade-flow-error';
import { ManualTradeTicket } from '../manual-trade-ticket/manual-trade-ticket';

type ManualAccount = Account & { brokerAccount: BrokerAccount };

export type ManualTradeView =
  | { status: 'loading' }
  | { status: 'ready'; accounts: ManualAccount[]; markets: MarketResponse[] }
  | { status: 'error'; message: string };

@Component({
  selector: 'app-manual-trade-page',
  imports: [AsyncPipe, ReactiveFormsModule, RouterLink, ManualTradeTicket],
  templateUrl: './manual-trade-page.html',
  styleUrl: './manual-trade-page.scss',
})
export class ManualTradePage {
  private readonly accountService = inject(AccountService);
  private readonly brokerAccountService = inject(BrokerAccountService);
  private readonly marketService = inject(MarketService);
  private readonly route = inject(ActivatedRoute);

  readonly selectionForm = new FormGroup({
    accountId: new FormControl('', { nonNullable: true }),
    marketId: new FormControl('', { nonNullable: true }),
  });

  readonly view$: Observable<ManualTradeView> = combineLatest({
    accounts: this.accountService.getAccounts(),
    brokerAccounts: this.brokerAccountService.list(),
    markets: this.marketService.findAll(),
  }).pipe(
    map(({ accounts, brokerAccounts, markets }) => ({
      status: 'ready' as const,
      accounts: accounts
        .map((account) => ({
          account,
          brokerAccount: brokerAccounts.find((broker) => broker.id === account.brokerAccountId),
        }))
        .filter(
          (value): value is { account: Account; brokerAccount: BrokerAccount } =>
            value.brokerAccount !== undefined &&
            this.supportsManualTrade(value.brokerAccount) &&
            value.account.tradePlanningProfileId !== null &&
            value.account.tradePlanningProfileId !== undefined,
        )
        .map(({ account, brokerAccount }) => ({ ...account, brokerAccount })),
      markets: markets.filter(
        (market) => market.identityResolved === true && market.marketState.tradable,
      ),
    })),
    map((view) => view as ManualTradeView),
    catchError((error: unknown) =>
      of<ManualTradeView>({
        status: 'error',
        message: tradeFlowErrorMessage(
          error,
          'Les comptes ou les marchés n’ont pas pu être chargés.',
        ),
      }),
    ),
    startWith<ManualTradeView>({ status: 'loading' }),
    shareReplay({ bufferSize: 1, refCount: true }),
  );

  constructor() {
    this.route.queryParamMap.subscribe((params) => {
      this.selectionForm.patchValue({
        accountId: params.get('accountId') ?? '',
        marketId: params.get('marketId') ?? '',
      });
    });
  }

  isBrokerAccount(account: ManualAccount): boolean {
    return account.brokerAccount.executionMode === 'LIVE';
  }

  selectedAccount(view: Extract<ManualTradeView, { status: 'ready' }>): ManualAccount | null {
    const accountId = this.selectionForm.controls.accountId.value;
    return view.accounts.find((account) => account.accountId === accountId) ?? null;
  }

  /** Orders on a cTrader account use the cTrader CFD, not another market with the same symbol. */
  selectableMarkets(view: Extract<ManualTradeView, { status: 'ready' }>): MarketResponse[] {
    const account = this.selectedAccount(view);
    return account !== null && this.isBrokerAccount(account)
      ? view.markets.filter(
          (market) => market.provider === 'CTRADER' && market.productType === 'CFD',
        )
      : view.markets;
  }

  selectedMarket(view: Extract<ManualTradeView, { status: 'ready' }>): MarketResponse | null {
    const marketId = this.selectionForm.controls.marketId.value;
    return this.selectableMarkets(view).find((market) => market.marketId === marketId) ?? null;
  }

  private supportsManualTrade(account: BrokerAccount): boolean {
    return (
      account.executionMode === 'PAPER' ||
      (account.provider === CTRADER_PROVIDER_REGISTRATION_REFERENCE &&
        account.connectionStatus === 'CONNECTED')
    );
  }
}
