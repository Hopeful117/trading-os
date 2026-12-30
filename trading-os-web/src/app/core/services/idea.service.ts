import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { Observable } from 'rxjs';

import { environment } from '../../../environments/environment';
import { CheckedIdeas, ProposedIdeas, RangeForecast } from '../models/idea.model';

@Injectable({ providedIn: 'root' })
export class IdeaService {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.gatewayUrl}v1/intelligence`;

  /** The ideas of the rules of Market Intelligence, and what they announce. */
  proposed(): Observable<ProposedIdeas> {
    return this.http.get<ProposedIdeas>(`${this.base}/trade-ideas`);
  }

  /** The ideas of the trader and of Claude during the last 30 days. */
  checked(): Observable<CheckedIdeas> {
    return this.http.get<CheckedIdeas>(`${this.base}/checked-ideas`);
  }

  forecast(marketId: string): Observable<RangeForecast> {
    return this.http.get<RangeForecast>(
      `${this.base}/range-forecasts/${encodeURIComponent(marketId)}`,
    );
  }
}
