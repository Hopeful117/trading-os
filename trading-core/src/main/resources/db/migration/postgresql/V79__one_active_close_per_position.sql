-- The scope of a cTrader close contains the time of the reading, so uq_active_command_per_scope never
-- stops a second close. That index stays: for Kraken, one scope covers several positions.
-- The newest unfinished close of a position is kept; checking it tells the state of the position.
UPDATE position_close_command older
SET status = 'SUPERSEDED', version = older.version + 1
WHERE older.status IN ('CREATED', 'SUBMITTED', 'ACKNOWLEDGED', 'UNKNOWN')
  AND EXISTS (SELECT 1 FROM position_close_command newer
              WHERE newer.broker_account_id = older.broker_account_id
                AND newer.broker_position_reference = older.broker_position_reference
                AND newer.status IN ('CREATED', 'SUBMITTED', 'ACKNOWLEDGED', 'UNKNOWN')
                AND (newer.created_at, newer.id) > (older.created_at, older.id));

CREATE UNIQUE INDEX uq_active_close_per_position
    ON position_close_command (broker_account_id, broker_position_reference)
    WHERE status IN ('CREATED', 'SUBMITTED', 'ACKNOWLEDGED', 'UNKNOWN');
