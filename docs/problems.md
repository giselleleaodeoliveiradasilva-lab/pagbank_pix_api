# Tipos de problema da PIX Key API

Todos os erros da API seguem a [RFC 9457 (Problem Details for HTTP APIs)](https://www.rfc-editor.org/rfc/rfc9457)
e saem com `Content-Type: application/problem+json`. O campo `type` de cada resposta aponta para uma das seções abaixo.

**Para quem integra:** use o `type` para decidir o que fazer. O `title` é fixo para cada tipo, mas o `detail` é um
texto para pessoas e pode mudar.

| Campo | Descrição |
|---|---|
| `type` | URI do tipo de problema (esta página + âncora) |
| `title` | Resumo fixo do tipo, em português |
| `status` | Código HTTP, igual ao da resposta |
| `detail` | Explicação desta ocorrência, em português e sem dados pessoais |
| `instance` | Caminho da requisição. Em `/by-key/{keyValue}`, o valor vem mascarado como `/by-key/***` |
| `timestamp` | Extensão: momento do erro, em ISO-8601 (UTC) |
| `correlationId` | Extensão: id da requisição, igual ao header `X-Correlation-Id`. Informe-o ao pedir suporte |
| `violations` | Extensão, só em `validation-error`: lista de `{ "field", "message" }` |

## validation-error

**400 — Dados inválidos.** Um ou mais campos do corpo não passaram na validação (CPF inválido, e-mail acima de
77 caracteres, telefone fora do formato, `keyType` ausente, valor informado para `RANDOM`). Cada campo com
problema aparece em `violations`. As mensagens descrevem a regra e não repetem o valor enviado.

## malformed-request

**400 — Requisição malformada.** O corpo está ausente, não é um JSON válido, traz um campo desconhecido ou um
valor de enum inexistente (o `detail` lista os valores aceitos).

## invalid-parameter

**400 — Parâmetro inválido.** Um parâmetro de rota ou de consulta tem formato errado: `id` que não é UUID,
`status` fora de `ACTIVE`/`INACTIVE` ou `sort` por um campo que não existe.

## unauthorized

**401 — Não autenticado.** A requisição não trouxe um token no header `Authorization: Bearer <token>`, ou o token é
inválido: malformado, vencido, assinado com outra chave ou sem o claim `sub` (o autor gravado na trilha de
auditoria). O header `WWW-Authenticate` indica o esquema `Bearer`.

## forbidden

**403 — Acesso negado.** O token é válido, mas não tem o escopo exigido: `pix-keys:read` para consultar e listar,
`pix-keys:write` para cadastrar e inativar, `pix-keys:audit` para a trilha de auditoria (`/{id}/audit`) e
`metrics:read` para `/actuator/prometheus`.

## pix-key-not-found

**404 — Chave PIX não encontrada.** Não existe chave com o `id` ou o valor informado.

## resource-not-found

**404 — Recurso não encontrado.** O caminho não corresponde a nenhuma rota da API.

## method-not-allowed

**405 — Método não suportado.** A rota existe, mas não aceita o método HTTP usado. O header `Allow` lista os
métodos aceitos.

## not-acceptable

**406 — Formato de resposta não suportado.** O header `Accept` pede um formato que a API não produz. Use
`application/json`.

## unsupported-media-type

**415 — Tipo de conteúdo não suportado.** O corpo foi enviado com um `Content-Type` diferente de
`application/json`.

## duplicate-pix-key

**409 — Chave PIX já cadastrada.** O valor já pertence a outra chave, ativa ou inativa.

## pix-key-already-inactive

**409 — Chave PIX já inativa.** A chave já tinha sido inativada. A operação não é repetida.

## concurrent-modification

**409 — Conflito de concorrência.** Outra requisição alterou a mesma chave ao mesmo tempo. Consulte a chave de
novo e, se ainda fizer sentido, repita a operação.

## idempotency-key-in-progress

**409 — Idempotency-Key em processamento.** Outra requisição com a mesma `Idempotency-Key` estava sendo gravada
ao mesmo tempo. Repita o pedido em instantes: se a outra requisição terminou, a resposta é o replay (`201` com
`Idempotent-Replayed: true`).

## idempotency-key-reused

**422 — Idempotency-Key reutilizada.** A `Idempotency-Key` já foi usada, nas últimas 24 horas, para cadastrar uma
chave com outro tipo ou outro valor. Gere uma nova `Idempotency-Key` para um novo cadastro.

## business-rule-violation

**422 — Regra de negócio violada.** Uma regra de negócio sem tipo próprio foi violada. É uma rede de segurança:
regras novas ganham um tipo específico.

## invalid-request

**4xx — Requisição inválida.** Outros erros do cliente sem tipo específico. O `status` traz o código exato.

## internal-error

**5xx — Erro interno.** Falha inesperada no servidor. A resposta traz só uma mensagem genérica, e o detalhe fica
no log, sem dados pessoais.
