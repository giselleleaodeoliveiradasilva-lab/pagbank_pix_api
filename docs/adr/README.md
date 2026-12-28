# Architecture Decision Records

Cada ADR registra uma decisão de arquitetura: o contexto, o que foi decidido e as consequências, inclusive as
negativas. São curtos de propósito. Uma decisão substituída não é apagada: ganha o status "Substituído por" e um novo
ADR.

| ADR | Decisão | Status |
|---|---|---|
| [0001](0001-registrar-decisoes-em-adrs.md) | Registrar decisões de arquitetura em ADRs | Aceito |
| [0002](0002-postgresql-flyway-h2-local.md) | PostgreSQL com Flyway em produção e H2 só para rodar localmente | Aceito |
| [0003](0003-testes-contra-postgresql-com-testcontainers.md) | Testes de repositório e integração contra PostgreSQL com Testcontainers | Aceito |
| [0004](0004-erros-rfc-9457.md) | Erros no padrão RFC 9457 (Problem Details), com um tipo por problema | Aceito |
| [0005](0005-dados-pessoais-fora-de-logs-e-erros.md) | Dados pessoais fora de logs, erros e métricas | Aceito |
| [0006](0006-idempotency-key-no-cadastro.md) | `Idempotency-Key` no cadastro, sem guardar o corpo do pedido | Aceito |
| [0007](0007-seguranca-jwt-resource-server.md) | Segurança com JWT (OAuth2 Resource Server) e escopos | Aceito |
| [0008](0008-observabilidade.md) | Observabilidade com Micrometer/Prometheus, correlation id e logs ECS | Aceito |
| [0009](0009-trilha-de-auditoria-sem-dados-pessoais.md) | Trilha de auditoria append-only, sem dados pessoais | Aceito |

Modelo para um novo ADR: copie um existente, numere em sequência e preencha **Contexto**, **Decisão** e
**Consequências**.
