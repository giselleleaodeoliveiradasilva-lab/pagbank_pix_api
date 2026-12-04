# ADR 0002 — PostgreSQL com Flyway em produção e H2 só para rodar localmente

- **Status:** Aceito
- **Data:** 2026-12-04

## Contexto

O projeto começou com H2 em memória e o Hibernate criando o schema (`ddl-auto`). Isso é prático para começar, mas
não mostra como a aplicação se comporta num banco real, e o schema gerado pelo Hibernate não tem histórico nem
revisão.

## Decisão

- PostgreSQL 17 no perfil `prod`, com as credenciais vindas só de variáveis de ambiente (`DB_URL`, `DB_USERNAME`,
  `DB_PASSWORD`), sem valor padrão.
- Schema versionado com Flyway em `src/main/resources/db/migration` (`V1__create_pix_keys.sql`,
  `V2__create_idempotency_keys.sql`). Migrations já aplicadas nunca são editadas: toda mudança é uma migration nova.
- O Hibernate roda com `ddl-auto: validate`: não cria nada, só confere se as entidades batem com o schema.
- H2 em memória continua no perfil padrão e no `dev`, para rodar sem Docker. As mesmas migrations rodam nele.

## Consequências

- O schema tem histórico, revisão em PR e é o mesmo em todos os ambientes.
- Constraints importantes (valor único da chave, checks de tipo e status, chave estrangeira da idempotência) ficam no
  banco, e não só no código.
- As migrations precisam ser SQL compatível com PostgreSQL e H2. Recursos específicos do PostgreSQL exigiriam
  migrations separadas por banco.
- O volume `pix-db-data` do Docker Compose guarda os dados entre execuções; `docker compose down -v` os apaga.
