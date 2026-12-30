import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { environment } from '../../../environments/environment';
import { TradeReview } from '../models/trade-review.model';

@Injectable({ providedIn: 'root' })
export class TradeReviewService {
  private readonly http = inject(HttpClient);

  /** The trades closed during the last days, and the ideas of the same period. */
  read(accountId: string, days: number, now = new Date()): Observable<TradeReview> {
    return this.http.get<TradeReview>(
      `${environment.gatewayUrl}v1/accounts/${encodeURIComponent(accountId)}/trade-review`,
      {
        params: {
          from: new Date(now.getTime() - days * 86_400_000).toISOString(),
          until: now.toISOString(),
        },
      },
    );
  }
}
