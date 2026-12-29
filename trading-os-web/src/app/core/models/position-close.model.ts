export type PositionCloseStatus =
  | 'CREATED'
  | 'SUBMITTED'
  | 'ACKNOWLEDGED'
  | 'REJECTED'
  | 'UNKNOWN'
  | 'CLOSED'
  | 'PARTIALLY_CLOSED'
  | 'NOT_SUBMITTED'
  | 'NOT_EXECUTED'
  | 'SUPERSEDED';

export type ReconciliationResult =
  | 'EXPOSURE_CONFIRMED_ABSENT'
  | 'EXPOSURE_CONFIRMED_PARTIAL'
  | 'COMMAND_CONFIRMED_NOT_EXECUTED'
  | 'RECONCILIATION_INCONCLUSIVE'
  | null;

export interface PositionCloseResponse {
  commandId: string;
  status: PositionCloseStatus;
  externalOrderId: string | null;
  failureReason: string | null;
  /** The reason in French; `failureReason` is its code. */
  failureDetail?: string | null;
  resolvedMutationScope: string | null;
  reconciliationResult: ReconciliationResult;
  brokerPositionReference?: string | null;
  requestedAt?: string | null;
}

export interface PositionCloseRequest {
  brokerPositionReference?: string;
  tradeId?: string;
}

export interface ReconcileCloseRequest {
  // Empty body for reconciliation
}
