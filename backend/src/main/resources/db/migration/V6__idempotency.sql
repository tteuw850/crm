-- Reserved V6: shared business idempotency, independent of teams and sessions.
-- No auth credentials or role grants. Runtime access remains disabled until the full chain is approved.
CREATE TABLE idempotency_records (
    principal_id uuid NOT NULL REFERENCES users(id),
    method varchar(20) NOT NULL CHECK (method IN ('POST','PATCH','PUT','DELETE')),
    canonical_route text NOT NULL CHECK (length(canonical_route) BETWEEN 1 AND 512 AND canonical_route LIKE '/api/v1/%'),
    idem_key varchar(128) NOT NULL CHECK (idem_key COLLATE "C" ~ '^[!-~]{1,128}$'),
    request_hash varchar(64) NOT NULL CHECK (request_hash COLLATE "C" ~ '^[0-9a-f]{64}$'),
    response_status integer,
    response_body text,
    expires_at timestamptz NOT NULL,
    CONSTRAINT pk_idempotency_records PRIMARY KEY (principal_id,method,canonical_route,idem_key),
    CONSTRAINT ck_idempotency_receipt CHECK (
        (response_status IS NULL AND response_body IS NULL)
        OR (response_status IS NOT NULL AND response_status BETWEEN 200 AND 299
            AND (response_body IS NULL OR octet_length(response_body)<=1048576))
    )
);
CREATE INDEX ix_idempotency_expiration ON idempotency_records(expires_at);

