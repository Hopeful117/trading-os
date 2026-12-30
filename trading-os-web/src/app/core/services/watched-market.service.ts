import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable, switchMap } from 'rxjs';

import { environment } from '../../../environments/environment';
import { MarketResponse } from '../models/market-response';
import {
  AccountMarket,
  ConfirmedProductType,
  WatchedMarketList,
} from '../models/watched-market.model';

@Injectable({ providedIn: 'root' })
export class WatchedMarketService {
  private readonly http = inject(HttpClient);
  private readonly watched = `${environment.gatewayUrl}v1/intelligence/market-watch/markets`;
  private readonly account = `${environment.gatewayUrl}v1/ctrader/markets`;

  list(): Observable<WatchedMarketList> {
    return this.http.get<WatchedMarketList>(this.watched);
  }

  add(marketId: string): Observable<WatchedMarketList> {
    return this.http.put<WatchedMarketList>(`${this.watched}/${marketId}`, null);
  }

  remove(symbol: string): Observable<WatchedMarketList> {
    return this.http.delete<WatchedMarketList>(this.watched, { params: { symbol } });
  }

  /** The markets of the cTrader account that Trading OS does not read yet. */
  accountMarkets(): Observable<AccountMarket[]> {
    return this.http.get<AccountMarket[]>(this.account);
  }

  /** Adds a market of the account to Trading OS, then watches it. */
  addFromAccount(
    market: AccountMarket,
    productType: ConfirmedProductType,
  ): Observable<WatchedMarketList> {
    return this.http
      .post<MarketResponse>(this.account, { providerName: market.providerName, productType })
      .pipe(switchMap((added) => this.add(added.marketId)));
  }
}
