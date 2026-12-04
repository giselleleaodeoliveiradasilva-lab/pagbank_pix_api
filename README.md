# PIX Key API

[![CI](https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/actions/workflows/ci.yml)
![Cobertura mínima](https://img.shields.io/badge/cobertura%20m%C3%ADnima-80%25%20%28gate%20JaCoCo%29-brightgreen)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F)

API REST para gerenciamento de chaves PIX (CPF, e-mail, telefone e chave aleatória), construída com **Java 21** e **Spring Boot 3**, com foco em código limpo, regras de negócio explícitas, segurança, proteção de dados pessoais e uma suíte de testes em vários níveis, incluindo integração contra PostgreSQL real.

## Destaques

| Área | O que está implementado |
|---|---|
| **Domínio** | Cadastro de chaves `CPF`, `EMAIL`, `PHONE` e `RANDOM`; validação por tipo (CPF com dígitos verificadores); consulta por ID e por valor; listagem paginada com filtro de status; inativação lógica, sem apagar nem alterar a chave |
| **Confiabilidade** | `Idempotency-Key` no cadastro (retry seguro, sem duplicar a chave); concorrência otimista com `@Version`; unicidade garantida no banco |
| **Segurança** | OAuth2 Resource Server com JWT e escopos de leitura, escrita e métricas; erros 401/403 no mesmo padrão da API; token local para testes no perfil `dev` |
| **Dados pessoais (LGPD)** | Nenhum CPF, e-mail ou telefone em logs, mensagens de erro ou métricas; path de `/by-key/` mascarado |
| **Erros** | RFC 9457 (Problem Details), com um `type` documentado para cada problema |
| **Observabilidade** | Métricas Prometheus (negócio e HTTP), correlation id por requisição e logs JSON (ECS) em produção |
| **Banco** | PostgreSQL 17 com schema versionado pelo Flyway; H2 para rodar localmente sem Docker |
| **Qualidade** | Testes unitários, de fatia e de integração contra PostgreSQL (Testcontainers), com gate de 80% de cobertura |
| **Entrega** | Dockerfile multi-stage, Docker Compose (API + PostgreSQL) e CI no GitHub Actions |
| **Documentação** | Swagger UI com autenticação, [tipos de erro](docs/problems.md) e [ADRs](docs/adr/README.md) com as decisões de arquitetura |

## Sumário

- [Como testar em 3 passos](#como-testar-em-3-passos)
- [Como executar](#como-executar)
- [Endpoints](#endpoints)
- [Segurança](#segurança)
- [Idempotência](#idempotência)
- [Regras de negócio](#regras-de-negócio)
- [Exemplos de uso](#exemplos-de-uso)
- [Formato de erro](#formato-de-erro)
- [Observabilidade](#observabilidade)
- [Arquitetura](#arquitetura)
- [Decisões técnicas](#decisões-técnicas)
- [Testes](#testes)
- [Integração contínua](#integração-contínua)
- [Stack](#stack)
- [Próximos passos](#próximos-passos)

## Como testar em 3 passos

Pré-requisito: JDK 21. O Maven Wrapper baixa o Maven sozinho.

1. **Suba a API no perfil `dev`** (H2 em memória, Swagger e console H2 ligados):

   ```bash
   ./mvnw spring-boot:run -Dspring-boot.run.profiles=dev
   ```

   No Windows (PowerShell), use `.\mvnw.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"`.

2. **Abra o Swagger:** http://localhost:8080/swagger-ui.html

3. **Gere um token e autorize:**
   1. Em **Token de desenvolvimento**, abra `POST /dev/token`, clique em **Try it out** e depois em **Execute**. O corpo de exemplo já pede leitura e escrita, o suficiente para usar todas as rotas de chaves PIX; com `{}`, o token sai com todos os escopos, inclusive `metrics:read`. O token vale por 1 hora.
   2. Copie o valor de `accessToken` da resposta.
   3. Clique em **Authorize** (cadeado, no topo da página), cole o token e confirme.

Pronto: as rotas de **Chaves PIX** passam a responder. Para ver a segurança funcionando, gere um token só com `{"scopes":["pix-keys:read"]}` e tente cadastrar uma chave: a resposta é `403`.

## Como executar

```bash
git clone https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api.git
cd pagbank_pix_api
```

### Localmente, com H2

**Pré-requisito:** JDK 21. O Maven Wrapper (`./mvnw`, ou `mvnw.cmd` no Windows) baixa o Maven sozinho.

```bash
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev    # H2 + Swagger + console H2 + POST /dev/token
./mvnw spring-boot:run                                   # H2 + Swagger, sem console H2 e sem /dev/token
```

| Recurso | URL |
|---|---|
| Swagger UI | http://localhost:8080/swagger-ui.html |
| Token local (só `dev`) | `POST` http://localhost:8080/dev/token |
| API | http://localhost:8080/api/v1/pix-keys |
| Console H2 (só `dev`) | http://localhost:8080/h2-console (JDBC URL `jdbc:h2:mem:pixdb`, usuário `sa`, senha vazia) |
| Health check | http://localhost:8080/actuator/health |
| Métricas (token com `metrics:read`) | http://localhost:8080/actuator/prometheus |

No H2, os dados vivem em memória e são perdidos ao reiniciar a aplicação.

### Com Docker (API + PostgreSQL)

**Pré-requisito:** Docker com Compose.

```bash
docker compose up --build
```

Sobe a API no perfil `prod` e um PostgreSQL 17. O Flyway aplica as migrations na subida, e os dados ficam no volume `pix-db-data`, que sobrevive a `docker compose down` e a novas subidas (só `docker compose down -v` o apaga). As credenciais e a `JWT_SECRET` do compose são só para a máquina local; para trocá-las, crie um `.env` (ignorado pelo git) com `POSTGRES_USER`, `POSTGRES_PASSWORD` e `JWT_SECRET`.

No perfil `prod`, o Swagger, o console H2 e o `POST /dev/token` ficam desligados: a API só valida tokens emitidos por um provedor de identidade (veja [Segurança](#segurança)).

### Perfis

| Perfil | Banco | Swagger UI | Console H2 | `POST /dev/token` | Log da aplicação |
|---|---|---|---|---|---|
| nenhum | H2 em memória | sim | não | não | `DEBUG`, em texto |
| `dev` | H2 em memória | sim | sim | sim | `DEBUG`, em texto |
| `prod` | PostgreSQL via `DB_URL`, `DB_USERNAME` e `DB_PASSWORD` | não | não | não | `INFO`, em JSON (ECS) |

O perfil `prod` não tem valores padrão: sem `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` e `JWT_SECRET`, a aplicação não sobe.

## Endpoints

| Método | Rota | Descrição | Escopo | Sucesso |
|---|---|---|---|---|
| `POST` | `/api/v1/pix-keys` | Cria uma chave (aceita `Idempotency-Key`) | `pix-keys:write` | `201` + header `Location` |
| `GET` | `/api/v1/pix-keys` | Lista chaves (paginado, filtro `status`) | `pix-keys:read` | `200` |
| `GET` | `/api/v1/pix-keys/{id}` | Busca por ID | `pix-keys:read` | `200` |
| `GET` | `/api/v1/pix-keys/by-key/{keyValue}` | Busca pelo valor da chave | `pix-keys:read` | `200` |
| `PATCH` | `/api/v1/pix-keys/{id}/inactivate` | Inativa a chave | `pix-keys:write` | `200` |
| `POST` | `/dev/token` | Gera um token local (só no perfil `dev`) | público | `200` |

Parâmetros de listagem: `status` (`ACTIVE` ou `INACTIVE`), `page`, `size` (máximo 100) e `sort` (padrão: `createdAt,desc`).

## Segurança

A API é um *resource server* OAuth2: toda rota de `/api/v1/pix-keys` exige um token JWT no header `Authorization: Bearer <token>`, validado pela assinatura (HS256), pelo algoritmo e pela data de validade. O acesso é decidido pelos escopos do token:

| Escopo | Libera |
|---|---|
| `pix-keys:read` | `GET` em `/api/v1/pix-keys/**` (listar, buscar por ID e por valor) |
| `pix-keys:write` | `POST` e `PATCH` em `/api/v1/pix-keys/**` (cadastrar e inativar) |
| `metrics:read` | `/actuator/prometheus` |

- São públicos: `/actuator/health`, `/actuator/info`, o Swagger e o OpenAPI (fora do `prod`) e o console H2 (só no `dev`). Qualquer outra rota exige token, para que nenhuma rota nova nasça pública.
- Sem token, ou com token inválido, a resposta é `401` `unauthorized`. Com token sem o escopo necessário, `403` `forbidden`. Os dois seguem o formato RFC 9457, com o path mascarado em `/by-key/***`.
- A chave HMAC vem de `JWT_SECRET` (pelo menos 32 bytes). No `prod` ela é obrigatória: sem ela, a aplicação não sobe. Fora dele, há uma chave padrão só para a máquina local.
- A API não emite tokens em produção: eles viriam de um provedor de identidade. Para testar localmente, o perfil `dev` tem o `POST /dev/token`:

```bash
# Token com todos os escopos (validade de 1 hora)
curl -X POST localhost:8080/dev/token

# Token só de leitura
curl -X POST localhost:8080/dev/token -H "Content-Type: application/json" -d '{"scopes":["pix-keys:read"]}'

# Usando o token
curl localhost:8080/api/v1/pix-keys -H "Authorization: Bearer <accessToken>"
```

Decisão registrada no [ADR 0007](docs/adr/0007-seguranca-jwt-resource-server.md).

## Idempotência

Uma falha de rede no meio do `POST` deixa o cliente sem saber se a chave foi criada. Para repetir o pedido com segurança, envie um UUID gerado pelo cliente no header `Idempotency-Key`:

```bash
curl -i -X POST localhost:8080/api/v1/pix-keys \
  -H "Authorization: Bearer <accessToken>" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: 6f1b2c9e-3d4a-4b8f-9a71-2e5c8d0f4a13" \
  -d '{"keyType":"CPF","keyValue":"52998224725"}'
```

| Situação | Resposta |
|---|---|
| Primeira vez | `201`, chave criada |
| Mesma `Idempotency-Key` e mesmo conteúdo | `201` com a mesma chave, o mesmo `Location` e o header `Idempotent-Replayed: true`. Nada é criado de novo |
| Mesma `Idempotency-Key` com outro conteúdo | `422` `idempotency-key-reused` |
| Mesma `Idempotency-Key` enquanto o primeiro pedido ainda está sendo gravado | `409` `idempotency-key-in-progress`: repita em instantes para receber o replay |
| Valor fora do formato UUID | `400` `invalid-parameter` |

- "Mesmo conteúdo" é comparado depois da normalização: `Ana@X.com` repete `ana@x.com`. Em `RANDOM`, basta o tipo, e o replay devolve o mesmo UUID gerado na primeira vez.
- A `Idempotency-Key` vale por 24 horas (`pixkeys.idempotency.ttl`). Depois disso pode ser reutilizada, e uma limpeza agendada (`pixkeys.idempotency.purge-interval`, a cada hora) apaga os registros vencidos.
- Sem o header, o comportamento é o de sempre: repetir o cadastro devolve `409` `duplicate-pix-key`.

Decisão registrada no [ADR 0006](docs/adr/0006-idempotency-key-no-cadastro.md).

## Regras de negócio

| Tipo | Formato aceito | Observação |
|---|---|---|
| `CPF` | 11 dígitos, sem pontuação | Valida os dígitos verificadores e rejeita sequências repetidas |
| `EMAIL` | E-mail válido, até 77 caracteres | Normalizado para minúsculas |
| `PHONE` | `+55` + DDD + celular iniciado em 9 (ex.: `+5521987654321`) | Formato único, sem máscara |
| `RANDOM` | Não informar o valor | O servidor gera um UUID |

- O valor da chave é **único**: tentar cadastrá-lo de novo retorna `409`.
- A chave nunca é alterada nem apagada. Ela só pode ser **inativada**, e inativar uma chave já inativa retorna `409`.
- Uma chave inativada continua ocupando o valor, ou seja, não pode ser recadastrada nesta versão.

## Exemplos de uso

Todas as chamadas abaixo exigem o header `Authorization: Bearer <token>` (veja [Segurança](#segurança)). Para encurtar, ele foi omitido.

```bash
# Criar uma chave CPF
curl -i -X POST localhost:8080/api/v1/pix-keys \
  -H "Content-Type: application/json" \
  -d '{"keyType":"CPF","keyValue":"52998224725"}'

# Criar uma chave aleatória (o servidor gera o valor)
curl -i -X POST localhost:8080/api/v1/pix-keys \
  -H "Content-Type: application/json" \
  -d '{"keyType":"RANDOM"}'

# Buscar por telefone (o "+" pode ir literal ou codificado como %2B)
curl localhost:8080/api/v1/pix-keys/by-key/%2B5521987654321

# Listar apenas chaves inativas
curl "localhost:8080/api/v1/pix-keys?status=INACTIVE&size=10"

# Inativar uma chave
curl -X PATCH localhost:8080/api/v1/pix-keys/{id}/inactivate
```

Exemplo de resposta de uma chave:

```json
{
  "id": "3f6c1c1e-6a52-4f0b-9e57-0d3b5d6f2a11",
  "keyType": "CPF",
  "keyValue": "52998224725",
  "status": "ACTIVE",
  "createdAt": "2026-10-12T14:03:21.512Z"
}
```

O campo `inactivatedAt` só aparece depois que a chave é inativada.

## Formato de erro

Todos os erros seguem a [RFC 9457 (Problem Details)](https://www.rfc-editor.org/rfc/rfc9457) e saem com `Content-Type: application/problem+json`:

```json
{
  "type": "https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/blob/main/docs/problems.md#validation-error",
  "title": "Dados inválidos",
  "status": 400,
  "detail": "Um ou mais campos são inválidos. Veja 'violations'.",
  "instance": "/api/v1/pix-keys",
  "timestamp": "2026-10-12T14:03:21.512Z",
  "correlationId": "9b2f4c1e-7d3a-4e8b-a1c5-2f6d8e0b4a77",
  "violations": [
    { "field": "keyValue", "message": "CPF inválido: informe 11 dígitos numéricos válidos" }
  ]
}
```

- `type` identifica o problema e aponta para a sua documentação em [`docs/problems.md`](docs/problems.md). O cliente deve decidir pelo `type`, e não pelo texto.
- `title` é fixo por tipo. `detail` explica a ocorrência e nunca repete o valor enviado.
- `instance` é o caminho da requisição. Em `/by-key/{keyValue}` ele sai mascarado (`/by-key/***`), porque o valor da chave é dado pessoal.
- `timestamp`, `correlationId` e `violations` são extensões. `correlationId` é o mesmo valor do header `X-Correlation-Id` da resposta, e `violations` só aparece em erros de validação.

| Status | `type` | Quando |
|---|---|---|
| `400` | `validation-error`, `malformed-request`, `invalid-parameter` | Validação, JSON malformado ou campo desconhecido, enum/UUID/`sort`/`Idempotency-Key` inválido |
| `401` / `403` | `unauthorized`, `forbidden` | Token ausente ou inválido; token sem o escopo necessário |
| `404` | `pix-key-not-found`, `resource-not-found` | Chave ou rota não encontrada |
| `405` / `415` | `method-not-allowed`, `unsupported-media-type` | Método HTTP ou `Content-Type` não suportado |
| `409` | `duplicate-pix-key`, `pix-key-already-inactive`, `concurrent-modification`, `idempotency-key-in-progress` | Chave duplicada, chave já inativa, conflito de concorrência, cadastro com a mesma `Idempotency-Key` em andamento |
| `422` | `idempotency-key-reused` | `Idempotency-Key` já usada com outro conteúdo |
| `500` | `internal-error` | Erro inesperado, com mensagem genérica (o detalhe fica só no log) |

## Observabilidade

**Correlation id.** Toda requisição recebe um id, devolvido no header `X-Correlation-Id` e no campo `correlationId` dos erros. Se o cliente enviar o header com um UUID, o mesmo id é usado. Qualquer outro valor é descartado e trocado por um UUID novo, para que o header não sirva para gravar dados pessoais ou linhas falsas no log. O id entra no MDC e aparece em todas as linhas de log daquela requisição:

```
INFO ... [3f6c1c1e-6a52-4f0b-9e57-0d3b5d6f2a11] b.c.pixkeys.service.PixKeyServiceImpl : Pix key created: id=..., type=CPF
```

**Logs em JSON no perfil `prod`.** Com o suporte nativo do Spring Boot, cada evento sai em uma linha no formato ECS (Elastic Common Schema), com o `correlationId` como campo próprio, pronto para Elastic, Loki ou CloudWatch:

```json
{"@timestamp":"2026-12-04T03:40:53.125944466Z","log":{"level":"INFO","logger":"br.com.pixkeys.service.PixKeyServiceImpl"},"process":{"pid":1,"thread":{"name":"http-nio-8080-exec-3"}},"service":{"name":"pix-key-api","version":"1.0.0","node":{}},"message":"Pix key created: id=e707dd1c-985d-407f-b673-751159bc97f7, type=EMAIL","correlationId":"fc16cb4c-388c-46e5-b012-c5b8b94f118c","ecs":{"version":"8.11"}}
```

**Métricas.** `/actuator/prometheus` expõe as métricas do Micrometer com a tag `application`. O endpoint exige um token com o escopo `metrics:read`, que o Prometheus envia com `authorization: { type: Bearer, credentials: <token> }` na configuração do scrape:

| Métrica | Tipo | Tags | O que mede |
|---|---|---|---|
| `pix_keys_registrations_total` | contador | `type` | Chaves cadastradas, por tipo |
| `pix_keys_inactivations_total` | contador | `type` | Chaves inativadas, por tipo |
| `pix_keys_idempotent_replays_total` | contador | | Cadastros repetidos com a mesma `Idempotency-Key`, que não criaram chave nova |
| `http_server_requests_seconds` | timer | `method`, `uri`, `status`, `outcome` | Latência e volume por rota |
| `jvm_*`, `hikaricp_*`, `process_*` | vários | | JVM, pool de conexões e processo |

O valor da chave nunca vira tag. As métricas HTTP usam o template da rota (`/api/v1/pix-keys/by-key/{keyValue}`), e não a URI real, o que também evita uma série por chave consultada.

## Arquitetura

Arquitetura em camadas, com dependências apontando sempre para baixo:

```
controller  →  service  →  repository  →  entity
     ↓            ↓
    dto        mapper / exception / validation
```

```
src/main/java/br/com/pixkeys/
├── config/         OpenAPI, relógio e agendamento
├── controller/     camada HTTP (sem regra de negócio)
├── service/        regras de negócio, transações e idempotência
├── repository/     acesso a dados (Spring Data JPA)
├── entity/         modelo de domínio (PixKey, IdempotencyKey)
├── enums/          PixKeyType, PixKeyStatus
├── dto/            records de request e response
├── mapper/         entidade → DTO
├── validation/     @ValidPixKey, PixKeyValidator, CpfValidator, KeyNormalizer
├── exception/      exceções de domínio, GlobalExceptionHandler, ProblemType, ProblemDetails
├── observability/  CorrelationIdFilter, PixKeyMetrics
└── security/       SecurityConfig, escopos, 401/403 em RFC 9457 e token local (dev)

src/main/resources/db/migration/   V1__create_pix_keys.sql, V2__create_idempotency_keys.sql
```

## Decisões técnicas

As decisões de arquitetura estão registradas como [ADRs em `docs/adr/`](docs/adr/README.md), cada uma com contexto, decisão e consequências:

| ADR | Decisão |
|---|---|
| [0002](docs/adr/0002-postgresql-flyway-h2-local.md) | PostgreSQL com Flyway em produção e H2 só para rodar localmente |
| [0003](docs/adr/0003-testes-contra-postgresql-com-testcontainers.md) | Testes de repositório e integração contra PostgreSQL com Testcontainers |
| [0004](docs/adr/0004-erros-rfc-9457.md) | Erros no padrão RFC 9457, com um tipo por problema |
| [0005](docs/adr/0005-dados-pessoais-fora-de-logs-e-erros.md) | Dados pessoais fora de logs, erros e métricas |
| [0006](docs/adr/0006-idempotency-key-no-cadastro.md) | `Idempotency-Key` no cadastro, sem guardar o corpo do pedido |
| [0007](docs/adr/0007-seguranca-jwt-resource-server.md) | Segurança com JWT (OAuth2 Resource Server) e escopos |
| [0008](docs/adr/0008-observabilidade.md) | Observabilidade com Micrometer/Prometheus, correlation id e logs ECS |

Decisões de código que valem para o projeto inteiro:

- **Entidade sem setters.** O estado só muda por comportamento (`inactivate()`), e a criação passa por um factory method que garante que toda chave nasce ativa.
- **DTOs como `record`.** O contrato da API é imutável e a entidade nunca é exposta.
- **Validação a nível de classe.** `keyValue` só faz sentido junto com `keyType`, então um único `@ValidPixKey` cruza os dois campos e reporta o erro no campo certo.
- **Unicidade em duas camadas.** O Service checa antes para dar uma resposta rápida e clara, e a constraint única do banco cobre a condição de corrida entre requisições simultâneas.
- **Concorrência otimista (`@Version`).** Duas inativações simultâneas não se sobrescrevem silenciosamente, e a segunda recebe `409`.
- **Normalização única** (minúsculas e trim) usada no cadastro e na consulta, de modo que `Ana@X.com` e `ana@x.com` são a mesma chave.
- **Paginação com contrato estável** (`VIA_DTO`), e `open-in-view` desligado para não esconder consultas na camada web.

## Testes

**Pré-requisitos:** JDK 21 e Docker rodando (os testes de repositório e integração sobem um PostgreSQL com Testcontainers).

```bash
./mvnw test      # todos os testes
./mvnw verify    # testes + relatório de cobertura + gate de 80%
```

O relatório de cobertura fica em `target/site/jacoco/index.html`.

| Nível | Ferramenta | O que cobre |
|---|---|---|
| Unitário | JUnit 5 + Mockito | Entidades, validadores (CPF, e-mail, telefone, fronteira de 77 caracteres), mapper, Service (normalização, duplicidade, inativação, idempotência e a ordem reserva → checagem → gravação) e chave do JWT |
| Repositório | `@DataJpaTest` + PostgreSQL (Testcontainers) | Constraint única (sem vazar o valor no log), imutabilidade do `keyValue`, `@Version` e consultas derivadas |
| Web | `@WebMvcTest` | Cada resposta do `GlobalExceptionHandler`, header `Location`, `Idempotency-Key` e formato de paginação |
| Integração | `@SpringBootTest` + MockMvc + PostgreSQL (Testcontainers) | Fluxo completo, normalização, `+` no telefone, paginação, idempotência (incluindo requisições simultâneas) e observabilidade |
| Segurança | `@SpringBootTest` com tokens assinados de verdade | 401 (sem token, malformado, vencido, outra chave), 403 por escopo, rotas públicas, `prometheus` protegido e `POST /dev/token` só no `dev` |
| Configuração | `@SpringBootTest` por perfil | Actuator, OpenAPI, perfil `dev` com console H2 e perfil `prod` com PostgreSQL e `JWT_SECRET` vindos do ambiente, sem Swagger e com log em `INFO` |

## Integração contínua

O workflow [`.github/workflows/ci.yml`](.github/workflows/ci.yml) roda a cada push na `main` e em todo pull request:

- **Build, testes e cobertura:** `./mvnw verify` com JDK 21, incluindo os testes com Testcontainers e o gate de 80% do JaCoCo. A cobertura de linhas aparece no resumo da execução, e o relatório HTML fica disponível como artefato.
- **Imagem Docker:** `docker build` do Dockerfile, para garantir que a imagem continua montando.

## Stack

| Item | Tecnologia |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 3.5.x (Web, Data JPA, Validation, Actuator, Security / OAuth2 Resource Server) |
| Banco | PostgreSQL 17 em produção; H2 em memória para desenvolvimento local |
| Migrations | Flyway (`db/migration`), com o Hibernate só validando o schema |
| Documentação | springdoc-openapi (Swagger UI), `docs/problems.md` e ADRs |
| Observabilidade | Micrometer + Prometheus, logs estruturados ECS |
| Testes | JUnit 5, Mockito, AssertJ, MockMvc, Spring Security Test, Testcontainers (PostgreSQL) |
| Cobertura | JaCoCo, com gate mínimo de 80% de linhas no `./mvnw verify` |
| Build | Maven (wrapper incluído) |
| Entrega | Dockerfile multi-stage, Docker Compose e GitHub Actions |

## Próximos passos

Itens opcionais, fora do escopo entregue:

- **Titular e conta:** vínculo da chave com titular e conta, limite de chaves por titular (pessoa física e jurídica, como no DICT do Banco Central) e o tipo `CNPJ`
- **Recadastro após carência:** permitir cadastrar de novo o valor de uma chave inativada depois de um período
- **Trilha de auditoria:** eventos de criação e inativação, com data e autor (o `sub` do token)
- **Rate limiting** no `/by-key/`, contra enumeração de chaves
- **Mascaramento nas listagens** (ex.: `***.982.247-**`), como reforço de LGPD
- **ArchUnit**, para garantir as regras da arquitetura em camadas, e **PIT**, para teste de mutação
- **Tokens RS256 com JWKS**, ao integrar com um provedor de identidade real ([ADR 0007](docs/adr/0007-seguranca-jwt-resource-server.md))
- **Collection `.http`** e exemplos com `@ExampleObject` no Swagger
- **Deploy público** com o link do Swagger
