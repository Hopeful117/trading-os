-- 'trade-plan-decision:submit-confirmed' has 36 characters, and these columns accepted 32.
ALTER TABLE agent_grant ALTER COLUMN permission TYPE VARCHAR(64);
ALTER TABLE agent_authorization_audit_event ALTER COLUMN permission TYPE VARCHAR(64);
