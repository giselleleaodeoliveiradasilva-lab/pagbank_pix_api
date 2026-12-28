# PIX Key API

[![CI](https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/actions/workflows/ci.yml)
![Cobertura mínima](https://img.shields.io/badge/cobertura%20m%C3%ADnima-80%25%20%28gate%20JaCoCo%29-brightgreen)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F)

API REST para cadastro, consulta e inativação de **chaves PIX** dos tipos CPF, e-mail, telefone e chave aleatória.

## Visão geral

Uma chave PIX liga um identificador fácil de lembrar (CPF, e-mail, telefone ou um UUID aleatório) a uma conta. Esta API cuida do ciclo de vida dessas chaves: valida cada tipo com as suas regras, garante que um valor só exista uma vez, permite consultar por ID ou pelo próprio valor e inativa chaves sem apagá-las, preservando o histórico para auditoria.

O projeto foi construído como portfólio de backend Java, com foco em problemas reais de sistemas de pagamento:

- **Retry seguro:** uma falha de rede no meio do cadastro não pode criar a chave duas vezes (`Idempotency-Key`).
- **Segurança:** toda rota exige token JWT, com escopos separados para leitura, escrita, auditoria e métricas.
- **Auditoria:** quem criou e quem inativou cada chave, em qual requisição, numa trilha imutável e sem dados pessoais.
- **Dados pessoais (LGPD):** CPF, e-mail e telefone nunca aparecem em logs, mensagens de erro ou métricas.
- **Erros previsíveis:** um único formato padronizado (RFC 9457), com um tipo documentado para cada problema.
- **Operação:** métricas Prometheus (inclusive da limpeza agendada), correlation id por requisição e logs JSON em produção.

## Sumário

- [Funcionalidades](#funcionalidades)
- [Regras de negócio](#regras-de-negócio)
- [Stack](#stack)
- [Arquitetura](#arquitetura)
- [Como executar](#como-executar)
- [Autenticação](#autenticação)
- [Endpoints e exemplos](#endpoints-e-exemplos)
- [Idempotência](#idempotência)
- [Trilha de auditoria](#trilha-de-auditoria)
- [Formato de erro](#formato-de-erro)
- [Observabilidade](#observabilidade)
- [Testes](#testes)
- [Integração contínua e Docker](#integração-contínua-e-docker)
- [Decisões de arquitetura (ADRs)](#decisões-de-arquitetura-adrs)
- [Próximos passos](#próximos-passos)

## Funcionalidades

- Cadastro de chaves `CPF`, `EMAIL`, `PHONE` e `RANDOM`, com validação específica para cada tipo.
- Consulta por ID e pelo valor da chave (`/by-key/{keyValue}`).
- Listagem paginada, com filtro opcional por status e ordenação.
- Inativação lógica: a chave nunca é apagada nem alterada.
- Cadastro idempotente com o header `Idempotency-Key`.
- Trilha de auditoria append-only (`CREATED` e `INACTIVATED`), com o `sub` do token e o correlation id, gravada na
  mesma transação da operação e consultada em `GET /{id}/audit` com o escopo `pix-keys:audit`.
- Autenticação JWT (OAuth2 Resource Server) e autorização por escopo; token local para testes no perfil `dev`.
- Erros no padrão RFC 9457 (Problem Details), com os tipos documentados em [`docs/problems.md`](docs/problems.md).
- Métricas de negócio, HTTP e da limpeza agendada das `Idempotency-Key` no formato Prometheus, correlation id e logs
  estruturados (ECS) em produção.
- Documentação interativa no Swagger UI, com o botão **Authorize** para usar o token.

## Regras de negócio

| Tipo | Formato aceito | Observação |
|---|---|---|
| `CPF` | 11 dígitos, sem pontuação | Valida os dígitos verificadores e rejeita sequências repetidas (`11111111111`) |
| `EMAIL` | E-mail válido, até 77 caracteres | Normalizado (trim e minúsculas) no cadastro e na consulta |
| `PHONE` | `+55` + DDD + celular iniciado em 9 (ex.: `+5521987654321`) | Formato único, sem máscara; telefone fixo é recusado |
| `RANDOM` | Não informar o valor | O servidor gera um UUID; enviar `keyValue` é erro |

- **O valor é único.** Tentar cadastrar um valor existente, ativo ou inativo, devolve `409`. A unicidade é checada no serviço e garantida por uma constraint única no banco, que cobre requisições simultâneas.
- **A chave é imutável.** Ela não é alterada nem apagada: só pode ser inativada. Inativar uma chave já inativa devolve `409`.
- **Chave inativa continua ocupando o valor.** Nesta versão, ela não pode ser recadastrada.
- **Concorrência otimista.** Duas inativações simultâneas da mesma chave não se sobrescrevem (`@Version`); a segunda recebe `409`.
- **Normalização única.** `Ana@Exemplo.COM` e `ana@exemplo.com` são a mesma chave, no cadastro e na busca.

## Stack

| Item | Tecnologia |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 3.5 (Web, Data JPA, Validation, Actuator, Security / OAuth2 Resource Server) |
| Banco | PostgreSQL 17 (perfil `prod` e testes); H2 em memória para rodar localmente |
| Migrations | Flyway; o Hibernate roda com `ddl-auto: validate` |
| Documentação | springdoc-openapi (Swagger UI), [`docs/problems.md`](docs/problems.md) e [ADRs](docs/adr/README.md) |
| Observabilidade | Micrometer + Prometheus, correlation id (MDC) e logs estruturados ECS |
| Testes | JUnit 5, Mockito, AssertJ, MockMvc, Spring Security Test e Testcontainers (PostgreSQL) |
| Cobertura | JaCoCo, com gate mínimo de 80% de linhas no `./mvnw verify` |
| Build e entrega | Maven Wrapper, Dockerfile multi-stage, Docker Compose e GitHub Actions |

## Arquitetura

Arquitetura em camadas, com as dependências apontando sempre para baixo. O controller só conhece DTOs e o serviço; a entidade nunca sai do serviço sem passar pelo mapper.

```
controller  →  service  →  repository  →  entity
     ↓            ↓
    dto        mapper / exception / validation
```

```
src/main/java/br/com/pixkeys/
├── config/         OpenAPI (com o esquema bearer), relógio e agendamento
├── controller/     camada HTTP, sem regra de negócio
├── service/        regras de negócio, transações, idempotência (e a limpeza agendada) e auditoria
├── repository/     Spring Data JPA
├── entity/         PixKey, IdempotencyKey e PixKeyAuditEvent (sem setters; estado muda por comportamento)
├── enums/          PixKeyType, PixKeyStatus, PixKeyAuditEventType
├── dto/            records de request e response
├── mapper/         entidade → DTO
├── validation/     @ValidPixKey, PixKeyValidator, CpfValidator, KeyNormalizer
├── exception/      exceções de domínio, GlobalExceptionHandler, ProblemType, ProblemDetails
├── observability/  CorrelationIdFilter, PixKeyMetrics, IdempotencyPurgeMetrics
└── security/       SecurityConfig, escopos, autor da auditoria (sub do JWT), 401/403 em RFC 9457 e emissor de
                    token do perfil dev

src/main/resources/
├── application.yml, application-dev.yml, application-prod.yml
└── db/migration/   V1__create_pix_keys.sql, V2__create_idempotency_keys.sql, V3__create_pix_key_audit_events.sql
```

## Como executar

```bash
git clone https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api.git
cd pagbank_pix_api
```

### Opção 1: localmente, no perfil `dev` (recomendado para conhecer a API)

**Pré-requisito:** JDK 21. O Maven Wrapper baixa o Maven sozinho; não é preciso Docker.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
```

No Windows (PowerShell): `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"`.

Quando aparecer `Started PixKeyApiApplication`, a API está no ar:

| Recurso | Endereço |
|---|---|
| Swagger UI | http://localhost:8080/swagger-ui.html |
| Token local | `POST` http://localhost:8080/dev/token |
| API | http://localhost:8080/api/v1/pix-keys |
| Console H2 | http://localhost:8080/h2-console (JDBC URL `jdbc:h2:mem:pixdb`, usuário `sa`, senha vazia) |
| Health check | http://localhost:8080/actuator/health |
| Métricas | http://localhost:8080/actuator/prometheus (exige token com `metrics:read`) |

No perfil `dev` o banco é H2 em memória: os dados são perdidos ao reiniciar.

### Opção 2: com Docker (API + PostgreSQL, perfil `prod`)

**Pré-requisito:** Docker com Compose.

```bash
docker compose up --build
```

Sobe a API no perfil `prod` e um PostgreSQL 17. O Flyway aplica as migrations na subida, e os dados ficam no volume `pix-db-data`, que sobrevive a `docker compose down` (só `docker compose down -v` o apaga).

No perfil `prod`, o Swagger, o console H2 e o `POST /dev/token` ficam desligados: a API só valida tokens, que em produção viriam de um provedor de identidade. Para conferir o ambiente, http://localhost:8080/actuator/health responde `UP`, e qualquer rota da API sem token responde `401`.

As credenciais e a `JWT_SECRET` do `docker-compose.yml` são só para a máquina local. Para trocá-las, crie um `.env` (já ignorado pelo git) com `POSTGRES_USER`, `POSTGRES_PASSWORD` e `JWT_SECRET`.

### Perfis

| Perfil | Banco | Swagger | Console H2 | `POST /dev/token` | Log |
|---|---|---|---|---|---|
| nenhum | H2 em memória | sim | não | não | texto, `DEBUG` na aplicação |
| `dev` | H2 em memória | sim | sim | sim | texto, `DEBUG` na aplicação |
| `prod` | PostgreSQL | não | não | não | JSON (ECS), `INFO` |

### Variáveis de ambiente e propriedades

| Variável / propriedade | Uso | Padrão |
|---|---|---|
| `SPRING_PROFILES_ACTIVE` | Perfil ativo (`dev` ou `prod`) | nenhum |
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | Conexão com o PostgreSQL no `prod` | sem padrão: obrigatórias |
| `JWT_SECRET` | Chave HMAC que assina e valida os tokens (mínimo de 32 bytes) | obrigatória no `prod`; fora dele há uma chave só para uso local |
| `pixkeys.idempotency.ttl` | Validade de uma `Idempotency-Key` | `PT24H` |
| `pixkeys.idempotency.purge-interval` | Intervalo da limpeza das `Idempotency-Key` vencidas | `PT1H` |
| `pixkeys.security.jwt.dev-token-ttl` | Validade dos tokens do `POST /dev/token` | `PT1H` |

No `prod`, a aplicação não sobe sem `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` e `JWT_SECRET`, nem com uma `JWT_SECRET` menor que 32 bytes.

## Autenticação

A API é um *resource server* OAuth2: toda rota de `/api/v1/pix-keys` exige um JWT no header `Authorization: Bearer <token>`. O token é validado pela assinatura (HS256), pelo algoritmo, pela validade e pela presença do `sub` (o autor gravado na trilha de auditoria), e o acesso é decidido pelos escopos:

| Escopo | Libera |
|---|---|
| `pix-keys:read` | `GET` em `/api/v1/pix-keys/**` (listar e consultar), exceto a trilha de auditoria |
| `pix-keys:write` | `POST` e `PATCH` em `/api/v1/pix-keys/**` (cadastrar e inativar) |
| `pix-keys:audit` | `GET /api/v1/pix-keys/{id}/audit` (trilha de auditoria) |
| `metrics:read` | `/actuator/prometheus` |

São públicos: `/actuator/health`, `/actuator/info`, o Swagger e o OpenAPI (fora do `prod`) e o console H2 (só no `dev`). Qualquer outra rota exige token, para que nenhuma rota nova nasça pública. Sem token, ou com token inválido, vencido ou sem `sub`, a resposta é `401`; com token sem o escopo necessário, `403`.

### Gerando um token no perfil `dev`

**Pelo Swagger:**
1. Abra http://localhost:8080/swagger-ui.html.
2. Em **Token de desenvolvimento**, abra `POST /dev/token`, clique em **Try it out** e em **Execute**. O corpo de exemplo pede `pix-keys:read` e `pix-keys:write`; com `{}`, o token sai com todos os escopos.
3. Copie o `accessToken` da resposta.
4. Clique em **Authorize** (cadeado no topo), cole o token e confirme. As rotas de **Chaves PIX** passam a responder.

**Pelo terminal:**

```bash
curl -X POST localhost:8080/dev/token \
  -H "Content-Type: application/json" \
  -d '{"scopes":["pix-keys:read","pix-keys:write"]}'
```

```json
{
  "accessToken": "eyJhbGciOiJIUzI1NiJ9.eyJpc3MiOiJwaXgta2V5LWFwaS1kZXYi...",
  "tokenType": "Bearer",
  "expiresInSeconds": 3600,
  "scope": "pix-keys:read pix-keys:write"
}
```

Sem corpo (`curl -X POST localhost:8080/dev/token`), o token sai com todos os escopos. Nos exemplos abaixo, `$TOKEN` é o valor de `accessToken`.

## Endpoints e exemplos

| Método | Rota | Descrição | Escopo | Sucesso |
|---|---|---|---|---|
| `POST` | `/api/v1/pix-keys` | Cadastra uma chave (aceita `Idempotency-Key`) | `pix-keys:write` | `201` + `Location` |
| `GET` | `/api/v1/pix-keys` | Lista chaves (paginado, filtro `status`) | `pix-keys:read` | `200` |
| `GET` | `/api/v1/pix-keys/{id}` | Busca por ID | `pix-keys:read` | `200` |
| `GET` | `/api/v1/pix-keys/by-key/{keyValue}` | Busca pelo valor da chave | `pix-keys:read` | `200` |
| `PATCH` | `/api/v1/pix-keys/{id}/inactivate` | Inativa a chave | `pix-keys:write` | `200` |
| `GET` | `/api/v1/pix-keys/{id}/audit` | Trilha de auditoria da chave | `pix-keys:audit` | `200` |
| `POST` | `/dev/token` | Gera um token local (só no perfil `dev`) | público | `200` |

### Cadastrar uma chave

```bash
curl -i -X POST localhost:8080/api/v1/pix-keys \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"keyType":"CPF","keyValue":"52998224725"}'
```

```
HTTP/1.1 201
Location: http://localhost:8080/api/v1/pix-keys/f37eccb0-fb8d-498c-a55f-852bef60006e
```

```json
{
  "id": "f37eccb0-fb8d-498c-a55f-852bef60006e",
  "keyType": "CPF",
  "keyValue": "52998224725",
  "status": "ACTIVE",
  "createdAt": "2026-12-04T21:11:34.237878Z"
}
```

Para uma chave aleatória, envie só o tipo (`{"keyType":"RANDOM"}`): o servidor gera o valor.

### Listar chaves

```bash
curl "localhost:8080/api/v1/pix-keys?status=ACTIVE&size=2" -H "Authorization: Bearer $TOKEN"
```

```json
{
  "content": [
    {
      "id": "6f942140-5773-41e7-bbf5-a1b9b3c4c3a0",
      "keyType": "RANDOM",
      "keyValue": "45bfe67e-b7a4-477f-99a8-d62e5b6be0bd",
      "status": "ACTIVE",
      "createdAt": "2026-12-04T21:11:34.432408Z"
    },
    {
      "id": "f37eccb0-fb8d-498c-a55f-852bef60006e",
      "keyType": "CPF",
      "keyValue": "52998224725",
      "status": "ACTIVE",
      "createdAt": "2026-12-04T21:11:34.237878Z"
    }
  ],
  "page": { "size": 2, "number": 0, "totalElements": 2, "totalPages": 1 }
}
```

Parâmetros: `status` (`ACTIVE` ou `INACTIVE`), `page`, `size` (padrão 10, máximo 100) e `sort` (padrão `createdAt,desc`).

### Consultar

```bash
curl localhost:8080/api/v1/pix-keys/f37eccb0-fb8d-498c-a55f-852bef60006e -H "Authorization: Bearer $TOKEN"
curl localhost:8080/api/v1/pix-keys/by-key/52998224725 -H "Authorization: Bearer $TOKEN"

# Telefone: o "+" pode ir literal ou codificado como %2B
curl localhost:8080/api/v1/pix-keys/by-key/%2B5521987654321 -H "Authorization: Bearer $TOKEN"
```

### Inativar

```bash
curl -X PATCH localhost:8080/api/v1/pix-keys/f37eccb0-fb8d-498c-a55f-852bef60006e/inactivate \
  -H "Authorization: Bearer $TOKEN"
```

```json
{
  "id": "f37eccb0-fb8d-498c-a55f-852bef60006e",
  "keyType": "CPF",
  "keyValue": "52998224725",
  "status": "INACTIVE",
  "createdAt": "2026-12-04T21:11:34.237878Z",
  "inactivatedAt": "2026-12-04T21:11:34.939808Z"
}
```

O campo `inactivatedAt` só aparece em chaves inativas. Repetir a inativação devolve `409` `pix-key-already-inactive`.

## Idempotência

Numa falha de rede durante o `POST`, o cliente não sabe se a chave foi criada. Para repetir o pedido com segurança, envie um UUID gerado pelo cliente no header `Idempotency-Key`:

```bash
curl -i -X POST localhost:8080/api/v1/pix-keys \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 6f1b2c9e-3d4a-4b8f-9a71-2e5c8d0f4a13" \
  -d '{"keyType":"CPF","keyValue":"52998224725"}'
```

| Situação | Resposta |
|---|---|
| Primeira vez | `201`, chave criada |
| Mesma `Idempotency-Key` e mesmo conteúdo | `201` com a mesma chave e o mesmo `Location`, mais o header `Idempotent-Replayed: true`; nada é criado de novo |
| Mesma `Idempotency-Key` com outro conteúdo | `422` `idempotency-key-reused` |
| Mesma `Idempotency-Key` enquanto o primeiro pedido ainda está sendo gravado | `409` `idempotency-key-in-progress`; repetir em instantes devolve o replay |
| Valor fora do formato UUID | `400` `invalid-parameter` |

- O conteúdo é comparado depois da normalização: `Ana@X.com` repete `ana@x.com`. Em `RANDOM`, basta o tipo, e o replay devolve o mesmo UUID gerado na primeira vez.
- A API não guarda uma cópia do pedido, que teria CPF, e-mail ou telefone: a tabela `idempotency_keys` liga a `Idempotency-Key` só ao id da chave criada.
- A `Idempotency-Key` vale por 24 horas e depois pode ser reutilizada. Uma limpeza agendada apaga os registros vencidos.
- Sem o header, repetir o cadastro devolve `409` `duplicate-pix-key`.

## Trilha de auditoria

Cada cadastro e cada inativação gravam um evento imutável em `pix_key_audit_events`, **na mesma transação** da
operação: se o evento não puder ser gravado, a operação inteira é desfeita. Replays de `Idempotency-Key` e operações
recusadas não geram evento.

```bash
curl localhost:8080/api/v1/pix-keys/f37eccb0-fb8d-498c-a55f-852bef60006e/audit -H "Authorization: Bearer $TOKEN"
```

```json
[
  {
    "id": "2b1e6f0c-8d7a-4c39-9f52-6a1d3e8b7c40",
    "pixKeyId": "f37eccb0-fb8d-498c-a55f-852bef60006e",
    "eventType": "CREATED",
    "actorSub": "dev-user",
    "correlationId": "bb152924-f406-43e1-b790-67040db09c4b",
    "occurredAt": "2026-12-04T21:11:34.237878Z"
  },
  {
    "id": "9c4d2a7e-1f3b-4e85-a6d0-5b8c7e2f1a93",
    "pixKeyId": "f37eccb0-fb8d-498c-a55f-852bef60006e",
    "eventType": "INACTIVATED",
    "actorSub": "dev-user",
    "correlationId": "4e0a7c1d-9b2f-4d63-8e15-c7a3f9b06d28",
    "occurredAt": "2026-12-04T21:11:34.939808Z"
  }
]
```

- **Sem dados pessoais:** o evento guarda só o id da chave, nunca o CPF, e-mail ou telefone.
- **Autor:** o `sub` do token. Ele identifica quem operou a chave, por isso a rota exige o escopo próprio
  `pix-keys:audit`, e o `sub` não vai para log nem para métrica.
- **`correlationId`:** o mesmo do header `X-Correlation-Id` da operação, para achar as linhas de log dela.
- **Append-only:** a entidade é imutável e o repositório não tem update nem delete. No banco, a chave com histórico
  não pode ser apagada (FK sem cascata) e há no máximo um evento de cada tipo por chave.
- Chave inexistente: `404` `pix-key-not-found`. Detalhes e limites em [ADR 0009](docs/adr/0009-trilha-de-auditoria-sem-dados-pessoais.md).

## Formato de erro

Todos os erros seguem a [RFC 9457](https://www.rfc-editor.org/rfc/rfc9457) e saem com `Content-Type: application/problem+json`. Exemplo real de um CPF inválido:

```json
{
  "type": "https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/blob/main/docs/problems.md#validation-error",
  "title": "Dados inválidos",
  "status": 400,
  "detail": "Um ou mais campos são inválidos. Veja 'violations'.",
  "instance": "/api/v1/pix-keys",
  "timestamp": "2026-12-04T21:11:34.683991600Z",
  "correlationId": "bb152924-f406-43e1-b790-67040db09c4b",
  "violations": [
    { "field": "keyValue", "message": "CPF inválido: informe 11 dígitos numéricos válidos" }
  ]
}
```

- `type` identifica o problema e aponta para a sua seção em [`docs/problems.md`](docs/problems.md). O cliente deve decidir pelo `type`, e não pelo texto.
- `detail` nunca repete o valor enviado, e em `/by-key/{keyValue}` o `instance` sai mascarado (`/by-key/***`).
- `correlationId` é o mesmo do header `X-Correlation-Id` da resposta e serve para localizar a requisição no log.

| Status | `type` | Quando |
|---|---|---|
| `400` | `validation-error`, `malformed-request`, `invalid-parameter` | Campo inválido, JSON malformado ou campo desconhecido, parâmetro (UUID, enum, `sort`, `Idempotency-Key`) inválido |
| `401` | `unauthorized` | Token ausente, malformado, vencido, assinado com outra chave ou sem `sub` |
| `403` | `forbidden` | Token sem o escopo necessário |
| `404` | `pix-key-not-found`, `resource-not-found` | Chave ou rota inexistente |
| `405` / `415` | `method-not-allowed`, `unsupported-media-type` | Método HTTP ou `Content-Type` não suportado |
| `409` | `duplicate-pix-key`, `pix-key-already-inactive`, `concurrent-modification`, `idempotency-key-in-progress` | Valor já cadastrado, chave já inativa, alteração concorrente, cadastro com a mesma `Idempotency-Key` em andamento |
| `422` | `idempotency-key-reused` | `Idempotency-Key` já usada com outro conteúdo |
| `500` | `internal-error` | Erro inesperado, com mensagem genérica (o detalhe fica só no log) |

## Observabilidade

**Correlation id.** Toda requisição recebe um id, devolvido no header `X-Correlation-Id`, gravado no MDC (aparece em todas as linhas de log da requisição) e incluído nos erros. Se o cliente enviar o header com um UUID, o mesmo id é usado; qualquer outro valor é trocado por um novo, para que o header não sirva para gravar dados pessoais ou linhas falsas no log.

**Logs JSON no `prod`.** Cada evento sai em uma linha no formato ECS (Elastic Common Schema), com o `correlationId` como campo próprio.

**Métricas.** `/actuator/prometheus` (escopo `metrics:read`) expõe as métricas do Micrometer:

| Métrica | Tags | O que mede |
|---|---|---|
| `pix_keys_registrations_total` | `type` | Chaves cadastradas, por tipo |
| `pix_keys_inactivations_total` | `type` | Chaves inativadas, por tipo |
| `pix_keys_idempotent_replays_total` | | Cadastros repetidos com a mesma `Idempotency-Key` |
| `pix_keys_idempotency_purged_total` | | `Idempotency-Key` vencidas apagadas pela limpeza agendada |
| `pix_keys_idempotency_purge_seconds` | `outcome` (`success`, `failure`) | Duração e número de execuções da limpeza |
| `pix_keys_idempotency_purge_last_success_seconds` | | Instante (epoch) da última limpeza bem-sucedida; base para alertar quando ela para de rodar |
| `http_server_requests_seconds` | `method`, `uri`, `status`, `outcome` | Latência e volume por rota |
| `jvm_*`, `hikaricp_*`, `process_*` | | JVM, pool de conexões e processo |

O valor da chave nunca vira tag, e as métricas HTTP usam o template da rota (`/by-key/{keyValue}`), e não a URI real.

**Limpeza das `Idempotency-Key`.** A cada `pixkeys.idempotency.purge-interval`, a rotina apaga os registros vencidos e
registra a execução nas métricas acima e numa linha de log com só o resultado, a quantidade e a duração
(`outcome=success, deleted=3, durationMs=4`). No `prod`, esses valores também saem como campos próprios do JSON
(`purge.outcome`, `purge.deleted`, `purge.duration_ms`). Uma falha é contada como `outcome="failure"`, logada com o
stack trace e não interrompe o agendamento.

## Testes

**Pré-requisitos:** JDK 21 e Docker rodando (os testes de repositório e integração sobem um PostgreSQL com Testcontainers).

```bash
./mvnw test      # todos os testes
./mvnw verify    # testes + relatório de cobertura + gate de 80%
```

O relatório de cobertura fica em `target/site/jacoco/index.html`.

| Nível | Ferramenta | O que cobre |
|---|---|---|
| Unitário | JUnit 5 + Mockito | Entidades, validadores (CPF, e-mail na fronteira de 77 caracteres, telefone), mapper, serviço (normalização, duplicidade, inativação, idempotência, auditoria), métricas e log da limpeza agendada, autor da auditoria e chave do JWT |
| Repositório | `@DataJpaTest` + PostgreSQL | Constraint única (sem vazar o valor no log), imutabilidade do `keyValue`, `@Version`, consultas e o schema da auditoria (FK sem cascata, um evento por tipo, `@Immutable`) |
| Web | `@WebMvcTest` | Cada resposta do `GlobalExceptionHandler`, `Location`, `Idempotency-Key` e paginação |
| Integração | `@SpringBootTest` + PostgreSQL | Fluxo completo, normalização, `+` no telefone, paginação, idempotência (incluindo requisições simultâneas), trilha de auditoria (incluindo o rollback da operação quando o evento falha) e observabilidade |
| Segurança | `@SpringBootTest` com tokens assinados de verdade | 401 (sem token, malformado, vencido, outra chave, sem `sub`), 403 por escopo (inclusive `pix-keys:audit`), autor da auditoria vindo do `sub`, rotas públicas e `POST /dev/token` só no `dev` |
| Configuração | `@SpringBootTest` por perfil | Actuator, OpenAPI e perfis `dev` e `prod` (PostgreSQL e `JWT_SECRET` vindos do ambiente, sem Swagger, log em `INFO`) |

Vários testes verificam diretamente que CPF, e-mail e telefone não aparecem no log nem no corpo dos erros.

## Integração contínua e Docker

- **CI ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)):** a cada push na `main` e em todo pull request, roda o `./mvnw verify` com JDK 21 (incluindo os testes com Testcontainers e o gate de 80%), publica o relatório do JaCoCo como artefato e faz o `docker build` da imagem.
- **Dockerfile multi-stage:** compila com o JDK 21 e roda só com a JRE 21 (Alpine), em camadas do Spring Boot e com usuário sem privilégios.
- **Docker Compose:** API no perfil `prod` e PostgreSQL 17, com healthcheck nos dois serviços e volume persistente.

## Decisões de arquitetura (ADRs)

As decisões estão registradas em [`docs/adr/`](docs/adr/README.md), cada uma com contexto, decisão e consequências:

| ADR | Decisão |
|---|---|
| [0002](docs/adr/0002-postgresql-flyway-h2-local.md) | PostgreSQL com Flyway em produção e H2 só para rodar localmente |
| [0003](docs/adr/0003-testes-contra-postgresql-com-testcontainers.md) | Testes de repositório e integração contra PostgreSQL com Testcontainers |
| [0004](docs/adr/0004-erros-rfc-9457.md) | Erros no padrão RFC 9457, com um tipo por problema |
| [0005](docs/adr/0005-dados-pessoais-fora-de-logs-e-erros.md) | Dados pessoais fora de logs, erros e métricas |
| [0006](docs/adr/0006-idempotency-key-no-cadastro.md) | `Idempotency-Key` no cadastro, sem guardar o corpo do pedido |
| [0007](docs/adr/0007-seguranca-jwt-resource-server.md) | Segurança com JWT (OAuth2 Resource Server) e escopos |
| [0008](docs/adr/0008-observabilidade.md) | Observabilidade com Micrometer/Prometheus, correlation id e logs ECS |
| [0009](docs/adr/0009-trilha-de-auditoria-sem-dados-pessoais.md) | Trilha de auditoria append-only, sem dados pessoais |

## Próximos passos

Evoluções planejadas, fora do escopo entregue.

**Testes e qualidade**
- **ArchUnit:** testes que garantam as regras das camadas (controller não acessa repository, entidade não depende de DTO).
- **PIT (teste de mutação):** medir se os testes detectam bugs, e não só se cobrem linhas.
- **Collection `.http`** e exemplos com `@ExampleObject` no Swagger, para testar a API sem montar as requisições à mão.

**Domínio**
- **Titular e conta:** vínculo da chave com titular e conta, limite de chaves por titular (pessoa física e jurídica, como no DICT do Banco Central) e o tipo `CNPJ`.
- **Recadastro após carência:** permitir cadastrar de novo o valor de uma chave inativada depois de um período.

**Segurança e privacidade**
- **Rate limiting** no `/by-key/`, contra enumeração de chaves.
- **Mascaramento do valor nas listagens** (ex.: `***.982.247-**`).
- **Append-only imposto pelo banco:** tirar `UPDATE` e `DELETE` da tabela de auditoria do usuário da aplicação no
  `prod` ([ADR 0009](docs/adr/0009-trilha-de-auditoria-sem-dados-pessoais.md)).
- **Tokens RS256 com JWKS**, ao integrar com um provedor de identidade real ([ADR 0007](docs/adr/0007-seguranca-jwt-resource-server.md)).

**Entrega**
- **Deploy público** com o link do Swagger.
