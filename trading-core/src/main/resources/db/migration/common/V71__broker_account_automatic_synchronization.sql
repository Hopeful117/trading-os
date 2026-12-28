-- Last automatic synchronization of a broker account, kept so that a restart neither repeats
-- a failed attempt early nor forgets why the account is paused.
CREATE TABLE broker_account_automatic_synchronization (
    broker_account_id UUID NOT NULL,
    last_attempt_at TIMESTAMP WITH TIME ZONE NOT NULL,
    last_outcome VARCHAR(40) NOT NULL,
    CONSTRAINT pk_broker_account_automatic_synchronization PRIMARY KEY (broker_account_id),
    CONSTRAINT fk_broker_account_automatic_synchronization_account
        FOREIGN KEY (broker_account_id) REFERENCES broker_account (id)
);
