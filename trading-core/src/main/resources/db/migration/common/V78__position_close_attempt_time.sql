-- When the close was last known to be on its way to the broker. A check needs it after a restart.
ALTER TABLE position_close_command ADD COLUMN attempted_at TIMESTAMP WITH TIME ZONE;

UPDATE position_close_command SET attempted_at = updated_at WHERE status <> 'CREATED';
