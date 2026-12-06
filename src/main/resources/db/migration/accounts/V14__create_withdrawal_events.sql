CREATE TABLE accounts.withdrawal_events (
    id uuid PRIMARY KEY,
    event_id varchar(200) NOT NULL UNIQUE,
    payload_hash varchar(64) NOT NULL,
    external_id varchar(100) NOT NULL,
    provider_id varchar(200) NOT NULL,
    amount bigint NOT NULL CHECK (amount >= 100),
    fee bigint NOT NULL CHECK (fee >= 0 AND fee <= amount),
    provider_status varchar(16) NOT NULL CHECK (provider_status IN ('COMPLETE','FAILED')),
    received_at timestamptz NOT NULL,
    processed_at timestamptz
);
CREATE INDEX idx_withdrawal_events_pending ON accounts.withdrawal_events(received_at)
    WHERE processed_at IS NULL;
