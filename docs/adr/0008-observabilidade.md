# ADR 0008 — Observabilidade com Micrometer/Prometheus, correlation id e logs ECS

- **Status:** Aceito
- **Data:** 2026-12-04

## Contexto

Sem métricas de negócio, sem um id que ligue as linhas de log de uma requisição e com logs em texto, investigar um
problema em produção depende de adivinhação.

## Decisão

- Micrometer com o registro Prometheus em `/actuator/prometheus` (protegido pelo escopo `metrics:read`).
- Métricas de negócio em `PixKeyMetrics`: `pix.keys.registrations` e `pix.keys.inactivations` (tag `type`) e
  `pix.keys.idempotent.replays`. Os contadores são registrados zerados na inicialização.
- `CorrelationIdFilter`: toda requisição tem um id no MDC e no header `X-Correlation-Id`. O header do cliente só é
  aceito se for UUID. O mesmo id vai no campo `correlationId` dos erros.
- No `prod`, logs estruturados em JSON (ECS), com o suporte nativo do Spring Boot e sem dependência nova.

## Consequências

- Volume, latência e erros por rota e por tipo de chave ficam visíveis num painel, e um erro relatado pelo cliente
  pode ser achado no log pelo `correlationId`.
- O sufixo `_created` é reservado pelo Prometheus, por isso o contador de cadastros se chama `registrations`.
- O formato JSON do log não pode ser testado na suíte (o Logback é inicializado uma vez por JVM): a configuração é
  testada, e o formato real é conferido rodando a imagem.
- Tracing distribuído (OpenTelemetry) não foi adotado: com um único serviço, o correlation id basta.
