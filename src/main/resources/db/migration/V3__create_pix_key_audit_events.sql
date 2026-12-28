-- Trilha de auditoria do ciclo de vida das chaves PIX: um evento imutável por criação e por inativação.
-- Guarda só referências (id da chave, sub do token, correlation id), nunca o valor da chave: CPF, e-mail e telefone
-- ficam apenas em pix_keys.
--
-- Append-only: a aplicação só insere e lê (entidade @Immutable, repositório sem update nem delete).
-- A FK sem cascata impede apagar uma chave que tem histórico.
-- A constraint única garante no máximo um evento de cada tipo por chave, porque uma chave nasce uma vez e só pode
-- ser inativada uma vez. Ela também cria o índice usado na consulta por chave.
CREATE TABLE pix_key_audit_events (
    id             UUID                        NOT NULL,
    pix_key_id     UUID                        NOT NULL,
    event_type     VARCHAR(20)                 NOT NULL,
    actor_sub      VARCHAR(255)                NOT NULL,
    correlation_id UUID,
    occurred_at    TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_pix_key_audit_events PRIMARY KEY (id),
    CONSTRAINT fk_pix_key_audit_events_pix_key FOREIGN KEY (pix_key_id) REFERENCES pix_keys (id),
    CONSTRAINT uk_pix_key_audit_events_key_event UNIQUE (pix_key_id, event_type),
    CONSTRAINT ck_pix_key_audit_events_event_type CHECK (event_type IN ('CREATED', 'INACTIVATED'))
);
