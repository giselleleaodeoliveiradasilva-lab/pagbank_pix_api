# ADR 0006 — `Idempotency-Key` no cadastro, sem guardar o corpo do pedido

- **Status:** Aceito
- **Data:** 2026-12-04

## Contexto

Numa falha de rede durante o `POST`, o cliente não sabe se a chave foi criada. Repetir o pedido devolvia `409`
(chave duplicada), sem a chave criada, e um cliente sem cuidado poderia tratar isso como erro. A abordagem comum é
guardar a resposta original por chave de idempotência, mas aqui ela traria uma cópia de CPF, e-mail ou telefone.

## Decisão

- Header opcional `Idempotency-Key` (UUID gerado pelo cliente) no `POST /api/v1/pix-keys`, válido por 24 horas.
- A tabela `idempotency_keys` guarda só a ligação entre a `Idempotency-Key` e o id da chave PIX criada. A repetição é
  comparada com a própria chave (tipo e valor normalizado).
- Mesmo conteúdo: `201` com a chave original e `Idempotent-Replayed: true`. Outro conteúdo: `422`
  `idempotency-key-reused`.
- A `Idempotency-Key` é reservada no início da transação, antes da checagem de duplicidade e do cadastro. Uma
  requisição concorrente com a mesma chave espera na chave primária e recebe `409` `idempotency-key-in-progress`; o
  retry recebe o replay.
- Uma limpeza agendada apaga os registros vencidos.

## Consequências

- Retries são seguros e nenhuma cópia do pedido é guardada.
- O replay devolve o estado atual da chave, e não a resposta original byte a byte (se a chave foi inativada depois,
  o replay mostra isso).
- A ordem "reservar antes de checar duplicidade" é essencial: a ordem contrária deixava uma corrida que devolvia
  `409 duplicate-pix-key` a um retry legítimo. Ela é coberta por teste unitário e por um teste de concorrência contra
  o PostgreSQL.
