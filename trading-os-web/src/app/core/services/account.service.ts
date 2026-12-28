import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  Account,
  AccountFactsRefresh,
  AutomaticSynchronizationStatus,
  BrokerAccountSynchronizationResult,
} from '../models/account.model';
import { environment } from '../../../environments/environment';

@Injectable({
  providedIn: 'root',
})
export class AccountService {
  constructor(private readonly http: HttpClient) {}
  getAccounts(): Observable<Account[]> {
    return this.http.get<Account[]>(`${environment.gatewayUrl}v1/accounts`);
  }
  getAccount(id: string): Observable<Account> {
    return this.http.get<Account>(`${environment.gatewayUrl}v1/accounts/${id}`);
  }

  synchronizeAccount(brokerAccountId: string): Observable<BrokerAccountSynchronizationResult> {
    return this.http.post<BrokerAccountSynchronizationResult>(
      `${environment.gatewayUrl}v2/accounts/${encodeURIComponent(brokerAccountId)}/synchronize`,
      {},
    );
  }

  /** Refreshes the broker facts of a trading account only when they are too old for a risk decision. */
  refreshOldFacts(accountId: string): Observable<AccountFactsRefresh> {
    return this.http.post<AccountFactsRefresh>(
      `${environment.gatewayUrl}v2/accounts/${encodeURIComponent(accountId)}/refresh-old-facts`,
      {},
    );
  }

  automaticSynchronization(): Observable<AutomaticSynchronizationStatus[]> {
    return this.http.get<AutomaticSynchronizationStatus[]>(
      `${environment.gatewayUrl}v2/accounts/automatic-synchronization`,
    );
  }

  synchronize(): Observable<string> {
    return this.http.post(
      `${environment.gatewayUrl}v1/accounts/synchronize`,
      {},
      {
        responseType: 'text',
      },
    );
  }
}
