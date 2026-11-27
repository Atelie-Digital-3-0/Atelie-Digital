CREATE TABLE accounts.sub_accounts (
    id uuid PRIMARY KEY,
    store_id uuid NOT NULL UNIQUE,
    provider_external_id varchar(200) UNIQUE,
    correlation_id uuid NOT NULL UNIQUE,
    status varchar(32) NOT NULL CHECK (status IN ('REQUESTED','ACTIVE','UNKNOWN','FAILED')),
    created_at timestamptz NOT NULL,
    version bigint NOT NULL DEFAULT 0
);
