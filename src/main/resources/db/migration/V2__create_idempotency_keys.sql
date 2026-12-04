-- Idempotency-Key do POST /api/v1/pix-keys. Guarda só a referência à chave criada, nunca o valor dela:
-- o pedido repetido é comparado com a própria chave PIX.
--
-- pix_key_id é nulo só durante a transação do cadastro: a Idempotency-Key é reservada antes de a chave PIX ser
-- gravada, para que uma requisição concorrente com a mesma Idempotency-Key espere na chave primária e seja
-- recusada como "em processamento", em vez de bater na constraint única do valor da chave.
CREATE TABLE idempotency_keys (
    idempotency_key UUID                        NOT NULL,
    pix_key_id      UUID,
    created_at      TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_idempotency_keys PRIMARY KEY (idempotency_key),
    CONSTRAINT fk_idempotency_keys_pix_key FOREIGN KEY (pix_key_id) REFERENCES pix_keys (id) ON DELETE CASCADE
);

-- A limpeza periódica apaga por data.
CREATE INDEX idx_idempotency_keys_created_at ON idempotency_keys (created_at);
