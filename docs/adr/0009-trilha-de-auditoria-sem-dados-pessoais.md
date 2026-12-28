# ADR 0009 — Trilha de auditoria append-only, sem dados pessoais

- **Status:** Aceito
- **Data:** 2026-12-28

## Contexto

A chave guarda só o estado atual (`status`, `createdAt`, `inactivatedAt`). Ela não diz quem cadastrou ou inativou,
nem em qual requisição. Para auditoria e investigação isso não basta. Mas uma trilha que copiasse o valor da chave
criaria mais um lugar com CPF, e-mail e telefone ([ADR 0005](0005-dados-pessoais-fora-de-logs-e-erros.md)).

## Decisão

- Tabela `pix_key_audit_events` (migration V3) com um evento imutável por operação: `CREATED` e `INACTIVATED`.
  Colunas: `id`, `pix_key_id`, `event_type`, `actor_sub`, `correlation_id` e `occurred_at`. **Não há coluna com o
  valor da chave**: a ligação é só pelo id.
- O autor é o `sub` do JWT validado. O decoder passou a recusar token sem `sub` com `401`, para que o erro apareça na
  entrada da requisição e não como um `500` no meio da operação. O `correlation_id` vem do MDC
  ([ADR 0008](0008-observabilidade.md)).
- **Mesma transação.** O evento é gravado pelo `PixKeyAuditService` com `Propagation.MANDATORY`, dentro da transação
  do cadastro ou da inativação: os dois são gravados juntos ou nenhum é. Chamar a gravação fora de uma transação lança
  `IllegalTransactionStateException`. Replays de `Idempotency-Key` e operações recusadas (`409`) não geram evento.
- **Append-only no código:** a entidade é `@Immutable` e o repositório estende `Repository`, com só `save` e a
  consulta. No banco, a FK para `pix_keys` não tem cascata (uma chave com histórico não pode ser apagada) e há no
  máximo um evento de cada tipo por chave.
- `GET /api/v1/pix-keys/{id}/audit` exige o escopo novo **`pix-keys:audit`**, e não o `pix-keys:read`: a trilha
  identifica quem operou cada chave, informação que nem todo leitor de chaves precisa ver (menor privilégio, como o
  `metrics:read`).

## Consequências

- Dá para responder "quem inativou esta chave e em qual requisição", e o `correlationId` leva às linhas de log
  daquela operação.
- Uma falha ao gravar o evento derruba a operação (`500`). Foi uma escolha consciente: operação sem trilha é pior do
  que operação recusada.
- O `sub` identifica uma pessoa ou um sistema. Por isso ele não vai para log nem para métrica, fica fora do
  `toString()` e só sai pela rota com escopo próprio. O provedor de identidade deve emitir um `sub` opaco, e nunca
  um e-mail ou CPF.
- O append-only não é imposto pelo banco: o usuário da aplicação ainda pode dar `UPDATE` ou `DELETE` direto no SQL.
  Em produção, o passo seguinte é tirar esses privilégios do usuário da aplicação nessa tabela (`REVOKE`) e deixar o
  dono do schema separado dele. Triggers não foram usados porque a mesma migration roda no H2 local.
- Como os eventos não podem ser apagados pela aplicação, os testes que commitam de verdade limpam as tabelas por
  JDBC (`DatabaseCleanup`).
