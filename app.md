# PIX Key API

API REST para gerenciamento de chaves PIX (CPF, e-mail, telefone e chave aleatória), construída com **Java 21** e **Spring Boot 3**, com foco em código limpo, regras de negócio explícitas e uma suíte de testes em três níveis.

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
| Banco | H2 em memória |
| Documentação | springdoc-openapi (Swagger UI) |
| Testes | JUnit 5, Mockito, AssertJ, MockMvc |
| Cobertura | JaCoCo, com gate mínimo de 80% de linhas no `mvn verify` |
| Build | Maven |

## Como executar

**Pré-requisitos:** JDK 21 e Maven 3.9+.

```bash
git clone https://github.com/https://github.com/giselleleaodeoliveiradasilva-lab/pix-key-api.git
cd pix-key-api
mvn spring-boot:run
```

| Recurso | URL |
|---|---|
| API | http://localhost:8080/api/v1/pix-keys |
| Swagger UI | http://localhost:8080/swagger-ui.html |
| Console H2 (perfil `dev`) | http://localhost:8080/h2-console |
| Health check | http://localhost:8080/actuator/health |
| Métricas (Prometheus, exige token com `metrics:read`) | http://localhost:8080/actuator/prometheus |
| Token local (perfil `dev`) | `POST` http://localhost:8080/dev/token |

Para o console H2, use a JDBC URL `jdbc:h2:mem:pixdb`, usuário `sa` e senha vazia. Os dados vivem em memória e são perdidos ao reiniciar a aplicação.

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

## Idempotência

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

## Regras de negócio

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

As decisões de arquitetura (banco, testes, erros, dados pessoais, idempotência, segurança e observabilidade) estão registradas em [`docs/adr/`](docs/adr/README.md). Decisões de código:

- **Entidade sem setters.** O estado só muda por comportamento (`inactivate()`), e a criação passa por um factory method que garante que toda chave nasce ativa.
- **DTOs como `record`.** O contrato da API é imutável e a entidade nunca é exposta.
- **Validação a nível de classe.** `keyValue` só faz sentido junto com `keyType`, então um único `@ValidPixKey` cruza os dois campos e reporta o erro no campo certo.
- **Unicidade em duas camadas.** O Service checa antes para dar uma resposta rápida e clara, e a constraint única do banco cobre a condição de corrida entre requisições simultâneas.
- **Concorrência otimista (`@Version`).** Duas inativações simultâneas não se sobrescrevem silenciosamente, e a segunda recebe `409`.
- **Idempotência sem guardar o corpo.** A `Idempotency-Key` aponta para a chave PIX criada, e a repetição é comparada com a própria chave (tipo e valor normalizado). Nenhuma cópia do pedido, que teria CPF, e-mail ou telefone, fica guardada. A chave é reservada antes do cadastro, então duas requisições simultâneas nunca criam duas chaves.
- **Normalização única** (minúsculas e trim) usada no cadastro e na consulta, de modo que `Ana@X.com` e `ana@x.com` são a mesma chave.
- **Sem dado pessoal em log ou mensagem de erro.** Só `id` e tipo são logados, e o `toString()` da entidade omite o valor da chave.
- **Erros previsíveis.** O handler global estende `ResponseEntityExceptionHandler`, então até os erros do próprio Spring MVC (404 de rota, 405, 415) saem no mesmo formato RFC 9457. O campo `instance` é sempre preenchido pelo handler com o caminho mascarado: se ficasse vazio, o Spring o completaria com a URI original, que em `/by-key/` traz o valor da chave.
- **Paginação com contrato estável** (`VIA_DTO`), e `open-in-view` desligado para não esconder consultas na camada web.

## Testes

```bash
./mvnw test      # todos os testes
./mvnw verify    # testes + relatório de cobertura + gate de 80%
```

O relatório de cobertura fica em `target/site/jacoco/index.html`.

| Nível | Ferramenta | O que cobre |
|---|---|---|
| Unitário | JUnit 5 + Mockito | Entidade, validadores (CPF, e-mail, telefone, fronteira de 77 caracteres), mapper e Service (normalização, duplicidade, corrida, inativação) |
| Repositório | `@DataJpaTest` | Constraint única, imutabilidade do `keyValue`, `@Version` e consultas derivadas |
| Web | `@WebMvcTest` | Cada resposta do `GlobalExceptionHandler`, header `Location` e formato de paginação |
| Integração | `@SpringBootTest` + MockMvc | Fluxo completo, normalização de e-mail, `+` no telefone, limites de paginação e `sort` inválido |

## Próximos passos

Itens opcionais, fora do escopo entregue (detalhados no README):

- Titular e conta, limite de chaves por titular e tipo `CNPJ`
- Recadastro de chaves inativadas após um período de carência
- Trilha de auditoria
- Rate limiting no `/by-key/`
- Mascaramento do valor da chave nas listagens
- ArchUnit e PIT (teste de mutação)
- Tokens RS256 com JWKS, ao integrar com um provedor de identidade real
- Collection `.http`, exemplos `@ExampleObject` no Swagger e deploy público
