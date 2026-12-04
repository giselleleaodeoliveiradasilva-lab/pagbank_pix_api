# PIX Key API

[![CI](https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/actions/workflows/ci.yml)
![Cobertura mínima](https://img.shields.io/badge/cobertura%20m%C3%ADnima-80%25%20%28gate%20JaCoCo%29-brightgreen)
![Java 21](https://img.shields.io/badge/Java-21-orange)
![Spring Boot 3.5](https://img.shields.io/badge/Spring%20Boot-3.5-6DB33F)

API REST para gerenciamento de chaves PIX (CPF, e-mail, telefone e chave aleatória), construída com **Java 21** e **Spring Boot 3**, com foco em código limpo, regras de negócio explícitas e uma suíte de testes em vários níveis, incluindo integração contra PostgreSQL real.

## Sumário

- [Funcionalidades](#funcionalidades)
- [Stack](#stack)
- [Como executar](#como-executar)
- [Endpoints](#endpoints)
- [Exemplos de uso](#exemplos-de-uso)
- [Segurança](#segurança)
- [Idempotência](#idempotência)
- [Regras de negócio](#regras-de-negócio)
- [Formato de erro](#formato-de-erro)
- [Arquitetura](#arquitetura)
- [Decisões técnicas](#decisões-técnicas)
- [Testes](#testes)
- [Integração contínua](#integração-contínua)
- [Observabilidade](#observabilidade)
- [Próximos passos](#próximos-passos)

## Funcionalidades

- Cadastro de chaves PIX dos tipos `CPF`, `EMAIL`, `PHONE` e `RANDOM`
- Listagem paginada, com filtro opcional por status
- Consulta por ID e pelo valor da chave
- Inativação lógica (a chave é mantida para auditoria)
- Validação por tipo de chave (CPF com dígitos verificadores, e-mail, telefone e chave aleatória gerada pelo servidor)
- Tratamento global de erros no padrão RFC 9457 (Problem Details), com um tipo documentado para cada problema
- Documentação interativa via Swagger UI
- Observabilidade: métricas no formato Prometheus, correlation id por requisição e logs em JSON em produção

## Stack

| Item | Tecnologia |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 3.5.x (Web, Data JPA, Validation, Actuator) |
| Banco | PostgreSQL 17 em produção; H2 em memória para desenvolvimento local |
| Migrations | Flyway (`db/migration`), com o Hibernate só validando o schema |
| Documentação | springdoc-openapi (Swagger UI) |
| Testes | JUnit 5, Mockito, AssertJ, MockMvc, Testcontainers (PostgreSQL) |
| Cobertura | JaCoCo, com gate mínimo de 80% de linhas no `./mvnw verify` |
| Build | Maven (wrapper incluído) |
| Entrega | Dockerfile multi-stage, Docker Compose e GitHub Actions |

## Como executar

```bash
git clone https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api.git
cd pagbank_pix_api
```

### Com Docker (API + PostgreSQL)

**Pré-requisito:** Docker com Compose.

```bash
docker compose up --build
```

Sobe a API no perfil `prod` e um PostgreSQL 17. O Flyway cria o schema na primeira subida, e os dados ficam no volume `pix-db-data` (`docker compose down -v` apaga tudo). As credenciais do banco são só para a máquina local; para trocá-las, crie um `.env` (ignorado pelo git) com `POSTGRES_USER`, `POSTGRES_PASSWORD` e `JWT_SECRET`.

No perfil `prod`, o Swagger UI e o console H2 ficam desligados.

### Localmente, com H2

**Pré-requisito:** JDK 21. O Maven Wrapper (`./mvnw`, ou `mvnw.cmd` no Windows) baixa o Maven sozinho.

```bash
./mvnw spring-boot:run                                   # H2 em memória
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev    # H2 + console web
```

| Recurso | URL |
|---|---|
| API | http://localhost:8080/api/v1/pix-keys |
| Swagger UI (fora do `prod`) | http://localhost:8080/swagger-ui.html |
| Console H2 (perfil `dev`) | http://localhost:8080/h2-console |
| Health check | http://localhost:8080/actuator/health |
| Métricas (Prometheus, exige token com `metrics:read`) | http://localhost:8080/actuator/prometheus |
| Token local (perfil `dev`) | `POST` http://localhost:8080/dev/token |

Para o console H2, use a JDBC URL `jdbc:h2:mem:pixdb`, usuário `sa` e senha vazia. Os dados vivem em memória e são perdidos ao reiniciar a aplicação.

### Perfis

| Perfil | Banco | Swagger UI | Console H2 | Log da aplicação |
|---|---|---|---|---|
| nenhum | H2 em memória | sim | não | `DEBUG`, em texto |
| `dev` | H2 em memória | sim | sim | `DEBUG`, em texto |
| `prod` | PostgreSQL via `DB_URL`, `DB_USERNAME` e `DB_PASSWORD` | não | não | `INFO`, em JSON (ECS) |

O perfil `prod` não tem credenciais padrão: sem `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` e `JWT_SECRET`, a aplicação não sobe.

## Endpoints

| Método | Rota | Descrição | Sucesso |
|---|---|---|---|
| `POST` | `/api/v1/pix-keys` | Cria uma chave (aceita `Idempotency-Key`) | `201` + header `Location` |
| `GET` | `/api/v1/pix-keys` | Lista chaves (paginado, filtro `status`) | `200` |
| `GET` | `/api/v1/pix-keys/{id}` | Busca por ID | `200` |
| `GET` | `/api/v1/pix-keys/by-key/{keyValue}` | Busca pelo valor da chave | `200` |
| `PATCH` | `/api/v1/pix-keys/{id}/inactivate` | Inativa a chave | `200` |

Parâmetros de listagem: `status` (`ACTIVE` ou `INACTIVE`), `page`, `size` (máximo 100) e `sort` (padrão: `createdAt,desc`).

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

No Swagger, gere o token em `POST /dev/token`, clique em **Authorize** e cole o `accessToken`.

Uma falha de rede no meio do `POST` deixa o cliente sem saber se a chave foi criada. Para repetir o pedido com segurança, envie um UUID gerado pelo cliente no header `Idempotency-Key`:

```bash
curl -i -X POST localhost:8080/api/v1/pix-keys \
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

| Tipo | Formato aceito | Observação |
|---|---|---|
| `CPF` | 11 dígitos, sem pontuação | Valida os dígitos verificadores e rejeita sequências repetidas |
| `EMAIL` | E-mail válido, até 77 caracteres | Normalizado para minúsculas |
| `PHONE` | `+55` + DDD + celular iniciado em 9 (ex.: `+5521987654321`) | Formato único, sem máscara |
| `RANDOM` | Não informar o valor | O servidor gera um UUID |

- O valor da chave é **único**: tentar cadastrá-lo de novo retorna `409`.
- O cadastro pode ser repetido com segurança enviando o header `Idempotency-Key` (veja [Idempotência](#idempotência)).
- A chave nunca é alterada nem apagada. Ela só pode ser **inativada**, e inativar uma chave já inativa retorna `409`.
- Uma chave inativada continua ocupando o valor, ou seja, não pode ser recadastrada nesta versão.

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
## Arquitetura

Arquitetura em camadas, com dependências apontando sempre para baixo:

```
controller  →  service  →  repository  →  entity
     ↓            ↓
    dto        mapper / exception / validation
```

```
src/main/java/br/com/pixkeys/
├── config/        configuração do OpenAPI
├── controller/    camada HTTP (sem regra de negócio)
├── service/       regras de negócio e transações
├── repository/    acesso a dados (Spring Data JPA)
├── entity/        modelo de domínio
├── enums/         PixKeyType, PixKeyStatus
├── dto/           records de request e response
├── mapper/        entidade → DTO
├── validation/    @ValidPixKey, PixKeyValidator, CpfValidator
└── exception/     exceções de domínio e GlobalExceptionHandler
```

## Decisões técnicas

- **Entidade sem setters.** O estado só muda por comportamento (`inactivate()`), e a criação passa por um factory method que garante que toda chave nasce ativa.
- **DTOs como `record`.** O contrato da API é imutável e a entidade nunca é exposta.
- **Validação a nível de classe.** `keyValue` só faz sentido junto com `keyType`, então um único `@ValidPixKey` cruza os dois campos e reporta o erro no campo certo.
- **Unicidade em duas camadas.** O Service checa antes para dar uma resposta rápida e clara, e a constraint única do banco cobre a condição de corrida entre requisições simultâneas.
- **Concorrência otimista (`@Version`).** Duas inativações simultâneas não se sobrescrevem silenciosamente, e a segunda recebe `409`.
- **Idempotência sem guardar o corpo.** A `Idempotency-Key` aponta para a chave PIX criada, e a repetição é comparada com a própria chave (tipo e valor normalizado). Nenhuma cópia do pedido, que teria CPF, e-mail ou telefone, fica guardada. A chave é reservada antes do cadastro, então duas requisições simultâneas nunca criam duas chaves.
- **Normalização única** (minúsculas e trim) usada no cadastro e na consulta, de modo que `Ana@X.com` e `ana@x.com` são a mesma chave.
- **Sem dado pessoal em log ou mensagem de erro.** Só `id` e tipo são logados, e o `toString()` da entidade omite o valor da chave. O log do Hibernate que repassaria a mensagem do banco numa violação de unicidade (com o valor duplicado) fica desligado.
- **Schema versionado com Flyway.** O Hibernate roda com `ddl-auto: validate`: ele não cria nada, só confere se as entidades batem com as migrations.
- **Testes contra o banco de produção.** Os testes de repositório e de integração sobem um PostgreSQL com Testcontainers, aplicando as mesmas migrations do ambiente real.
- **Configuração de produção sem segredos.** O perfil `prod` lê o banco de variáveis de ambiente e desliga Swagger e console H2.
- **Erros previsíveis.** O handler global estende `ResponseEntityExceptionHandler`, então até os erros do próprio Spring MVC (404 de rota, 405, 415) saem no mesmo formato RFC 9457. O campo `instance` é sempre preenchido pelo handler com o caminho mascarado: se ficasse vazio, o Spring o completaria com a URI original, que em `/by-key/` traz o valor da chave.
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
| Unitário | JUnit 5 + Mockito | Entidade, validadores (CPF, e-mail, telefone, fronteira de 77 caracteres), mapper e Service (normalização, duplicidade, corrida, inativação) |
| Repositório | `@DataJpaTest` + PostgreSQL (Testcontainers) | Constraint única (sem vazar o valor no log), imutabilidade do `keyValue`, `@Version` e consultas derivadas |
| Web | `@WebMvcTest` | Cada resposta do `GlobalExceptionHandler`, header `Location` e formato de paginação |
| Integração | `@SpringBootTest` + MockMvc + PostgreSQL (Testcontainers) | Fluxo completo, normalização de e-mail, `+` no telefone, limites de paginação e `sort` inválido |
| Configuração | `@SpringBootTest` por perfil | Actuator, OpenAPI, perfil `dev` com console H2 e perfil `prod` com PostgreSQL vindo das variáveis de ambiente, sem Swagger e com log em `INFO` |

## Integração contínua

O workflow [`.github/workflows/ci.yml`](.github/workflows/ci.yml) roda a cada push na `main` e em todo pull request:

- **Build, testes e cobertura:** `./mvnw verify` com JDK 21, incluindo os testes com Testcontainers e o gate de 80% do JaCoCo. A cobertura de linhas aparece no resumo da execução, e o relatório HTML fica disponível como artefato.
- **Imagem Docker:** `docker build` do Dockerfile, para garantir que a imagem continua montando.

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

## Próximos passos

- Vínculo da chave com titular e conta, e limite de chaves por titular
- Regra de recadastro de chaves inativadas após um período de carência
