# ADR 0005 — Dados pessoais fora de logs, erros e métricas

- **Status:** Aceito
- **Data:** 2026-12-04

## Contexto

O valor de uma chave PIX é CPF, e-mail ou telefone: dado pessoal, sujeito à LGPD. Ele pode vazar por caminhos pouco
óbvios: a URI de `/by-key/{keyValue}`, a mensagem do banco numa violação de unicidade, o `detail` que o Spring monta
para rotas inexistentes, headers enviados pelo cliente e tags de métricas.

## Decisão

- Logs registram só `id` e tipo da chave. O `toString()` da entidade omite o valor.
- Mensagens de erro nunca repetem o valor enviado. O `500` tem mensagem genérica, e o detalhe fica só no log.
- O path de `/by-key/` é mascarado (`/by-key/***`) no log e no `instance` dos erros, inclusive nos 401/403.
- O log do `SqlExceptionHelper` do Hibernate fica desligado, porque ele repetia o valor duplicado.
- O header `X-Correlation-Id` só aceita UUID; qualquer outro valor é trocado por um novo.
- Métricas nunca usam o valor como tag, e as métricas HTTP usam o template da rota.
- A `Idempotency-Key` guarda só o id da chave criada, nunca o corpo do pedido.
- Cada caminho de vazamento encontrado ganhou um teste que captura o log ou a resposta e verifica a ausência do valor.

## Consequências

- O risco residual fica documentado no CLAUDE.md: logs de nível `DEBUG` do Spring Web, access log do Tomcat e
  proxies ou ferramentas de APM que registram a URL podem gravar o valor de `/by-key/`.
- Depurar fica um pouco mais difícil, porque o valor nunca aparece no log; o `id` e o `correlationId` cobrem a
  rastreabilidade.
- O mascaramento do valor nas respostas de listagem ainda não foi feito (está em "Próximos passos").
