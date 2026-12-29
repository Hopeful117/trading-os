import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';

import { environment } from '../../../environments/environment';
import {
  ComingAnnouncements,
  comingAnnouncements,
  EconomicCalendar,
} from '../models/economic-calendar.model';
import { MarketComparison, MarketLinks } from '../models/market-comparison.model';
import { MarketReading } from '../models/market-reading.model';

@Injectable({ providedIn: 'root' })
export class MarketReadingService {
  private readonly http = inject(HttpClient);

  read(marketId: string): Observable<MarketReading> {
    return this.http.get<MarketReading>(
      `${environment.gatewayUrl}v1/intelligence/market-readings/${marketId}`,
    );
  }

  /** The announcements of the next 24 hours for one market. */
  announcements(marketId: string): Observable<ComingAnnouncements> {
    return this.http
      .get<EconomicCalendar>(`${environment.gatewayUrl}v1/intelligence/economic-calendar`, {
        params: { marketIds: marketId, days: 1 },
      })
      .pipe(map(comingAnnouncements));
  }

  /** Can take 25 seconds. The markets left out are in the answer. */
  compare(marketIds: string[]): Observable<MarketComparison> {
    return this.http.get<MarketComparison>(
      `${environment.gatewayUrl}v1/intelligence/market-comparison`,
      { params: { marketIds: marketIds.join(',') } },
    );
  }

  /** Can take 25 seconds too. */
  links(marketIds: string[]): Observable<MarketLinks> {
    return this.http.get<MarketLinks>(`${environment.gatewayUrl}v1/intelligence/market-links`, {
      params: { marketIds: marketIds.join(',') },
    });
  }
}
