CREATE TABLE pix_keys (
    id             UUID                        NOT NULL,
    version        BIGINT                      NOT NULL,
    key_type       VARCHAR(10)                 NOT NULL,
    key_value      VARCHAR(77)                 NOT NULL,
    status         VARCHAR(10)                 NOT NULL,
    created_at     TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    inactivated_at TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT pk_pix_keys PRIMARY KEY (id),
    CONSTRAINT uk_pix_keys_key_value UNIQUE (key_value),
    CONSTRAINT ck_pix_keys_key_type CHECK (key_type IN ('CPF', 'EMAIL', 'PHONE', 'RANDOM')),
    CONSTRAINT ck_pix_keys_status CHECK (status IN ('ACTIVE', 'INACTIVE'))
);

CREATE INDEX idx_pix_keys_status ON pix_keys (status);
