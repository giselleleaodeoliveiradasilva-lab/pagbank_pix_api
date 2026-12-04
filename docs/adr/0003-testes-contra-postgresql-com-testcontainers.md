# ADR 0003 — Testes de repositório e integração contra PostgreSQL com Testcontainers

- **Status:** Aceito
- **Data:** 2026-12-04

## Contexto

Testar com H2 esconde diferenças reais do PostgreSQL: mensagens e códigos de erro de constraint, locks, precisão de
`TIMESTAMP` e comportamento sob concorrência. Duas falhas deste projeto só apareceram contra o banco real: a
precisão das datas (nanossegundos no Java, microssegundos no banco) e uma corrida entre requisições simultâneas com a
mesma `Idempotency-Key`.

## Decisão

- Testes de repositório (`@DataJpaTest`) e de integração (`@SpringBootTest`) sobem um PostgreSQL 17 com
  Testcontainers (`PostgresContainerConfig`, via `@ServiceConnection`), aplicando as mesmas migrations da produção.
- A pirâmide segue o teste mais barato que prove o comportamento: unitário, depois fatia (`@WebMvcTest`,
  `@DataJpaTest`), depois `@SpringBootTest`.
- O `./mvnw verify` falha se a cobertura de linhas ficar abaixo de 80% (JaCoCo), localmente e na CI.

## Consequências

- Os testes pegam problemas que só existem no banco real, inclusive de concorrência.
- É preciso ter Docker rodando para a suíte completa, e ela é mais lenta que uma suíte só com H2.
- A CI roda os mesmos testes, então o resultado local e o da CI são comparáveis.
