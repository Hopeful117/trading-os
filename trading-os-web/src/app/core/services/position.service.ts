import { HttpClient } from '@angular/common/http';
import { Injectable } from '@angular/core';
import { map, Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ClosedTradeView, OpenPositionDashboardView } from '../models/dashboard-summary.model';
import { PositionIntelligenceView } from '../models/position-intelligence.model';
import { PositionFollowUp } from '../models/position-follow-up.model';
import { PositionCloseRequest, PositionCloseResponse } from '../models/position-close.model';

export interface OpenPositions {
  positions: OpenPositionDashboardView[];
  /** When the account was read: a position opened later is not in the list. */
  observedAt: string | null;
}

@Injectable({
  providedIn: 'root',
})
export class PositionService {
  constructor(private readonly http: HttpClient) {}

  getPositions(accountId: string): Observable<OpenPositions> {
    return this.http
      .get<OpenPositionDashboardView[]>(
        `${environment.gatewayUrl}v1/accounts/${accountId}/positions`,
        { observe: 'response' },
      )
      .pipe(
        map((response) => ({
          positions: response.body ?? [],
          observedAt: response.headers.get('X-Observed-At'),
        })),
      );
  }

  getClosedTrades(accountId: string): Observable<ClosedTradeView[]> {
    return this.http.get<ClosedTradeView[]>(
      `${environment.gatewayUrl}v1/accounts/${accountId}/closed-trades`,
    );
  }

  getPositionIntelligence(
    accountId: string,
    positionId: string,
  ): Observable<PositionIntelligenceView> {
    return this.http.get<PositionIntelligenceView>(
      `${environment.gatewayUrl}v1/accounts/${accountId}/positions/${encodeURIComponent(positionId)}/intelligence`,
    );
  }

  getPositionFollowUp(accountId: string, positionId: string): Observable<PositionFollowUp> {
    return this.http.get<PositionFollowUp>(
      `${environment.gatewayUrl}v1/accounts/${accountId}/positions/${encodeURIComponent(positionId)}/follow-up`,
    );
  }

  closePosition(
    accountId: string,
    brokerPositionReference: string,
    idempotencyKey: string,
  ): Observable<PositionCloseResponse> {
    const headers = { 'Idempotency-Key': idempotencyKey };
    const body: PositionCloseRequest = { brokerPositionReference };
    return this.http.post<PositionCloseResponse>(
      `${environment.gatewayUrl}v1/accounts/${accountId}/positions/close`,
      body,
      { headers },
    );
  }

  closePaperPosition(
    accountId: string,
    tradeId: string,
    idempotencyKey: string,
  ): Observable<PositionCloseResponse> {
    const headers = { 'Idempotency-Key': idempotencyKey };
    const body: PositionCloseRequest = { tradeId };
    return this.http.post<PositionCloseResponse>(
      `${environment.gatewayUrl}v1/accounts/${accountId}/positions/close`,
      body,
      { headers },
    );
  }

  /** The closes without a final result, also those of an earlier visit. */
  getUnfinishedCloses(accountId: string): Observable<PositionCloseResponse[]> {
    return this.http.get<PositionCloseResponse[]>(
      `${environment.gatewayUrl}v1/accounts/${accountId}/positions/close`,
    );
  }

  reconcileClose(accountId: string, commandId: string): Observable<PositionCloseResponse> {
    return this.http.post<PositionCloseResponse>(
      `${environment.gatewayUrl}v1/accounts/${accountId}/positions/close/${commandId}/reconcile`,
      {},
    );
  }
}
