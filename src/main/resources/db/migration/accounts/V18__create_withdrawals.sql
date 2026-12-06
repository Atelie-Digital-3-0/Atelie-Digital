CREATE TABLE accounts.withdrawals (
    id uuid PRIMARY KEY,
    sub_account_id uuid NOT NULL REFERENCES accounts.sub_accounts(id),
    external_id varchar(100) NOT NULL UNIQUE,
    provider_external_id varchar(200) UNIQUE,
    amount bigint NOT NULL CHECK (amount >= 100),
    fee bigint CHECK (fee >= 0 AND fee <= amount),
    net_amount bigint CHECK (net_amount >= 0),
    status varchar(32) NOT NULL CHECK (status IN ('REQUESTED','PROCESSING','COMPLETED','FAILED','UNKNOWN')),
    created_at timestamptz NOT NULL,
    updated_at timestamptz NOT NULL,
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT ck_withdrawal_net CHECK (fee IS NULL AND net_amount IS NULL OR net_amount = amount - fee)
);
CREATE INDEX idx_withdrawals_sub_account_created ON accounts.withdrawals(sub_account_id, created_at DESC);
CREATE INDEX idx_withdrawals_pending ON accounts.withdrawals(status, created_at)
    WHERE status IN ('REQUESTED','PROCESSING','UNKNOWN');
