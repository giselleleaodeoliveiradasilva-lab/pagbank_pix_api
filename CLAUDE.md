# CLAUDE.md

Guia para o Claude Code (e para qualquer pessoa) trabalhar neste repositório. A especificação funcional e o contrato da API estão no `README.md` (com os tipos de erro em `docs/problems.md` e as decisões em `docs/adr/`); este arquivo define **como** construir.

---

## 1. Descrição

**PIX Key API** é uma API REST para gerenciar chaves PIX dos tipos `CPF`, `EMAIL`, `PHONE` e `RANDOM`. Ela permite cadastrar, consultar (por ID ou por valor), listar com paginação e filtro de status, e inativar chaves. As chaves nunca são apagadas nem alteradas: só são inativadas, para fins de auditoria.

É um projeto de portfólio. O objetivo é mostrar código limpo, regras de negócio explícitas, tratamento de erros previsível e testes em vários níveis, e não volume de funcionalidades.

## 2. Stack

| Item | Tecnologia |
|---|---|
| Linguagem | Java 21 |
| Framework | Spring Boot 3.5.x (Web, Data JPA, Validation, Actuator) |
| Banco | PostgreSQL 17 + Flyway (perfil `prod` e testes de integração); H2 em memória no perfil padrão e no `dev` |
| Documentação | springdoc-openapi (Swagger UI) |
| Testes | JUnit 5, Mockito, AssertJ, MockMvc, Testcontainers (PostgreSQL) |
| Cobertura | JaCoCo, gate mínimo de 80% de linhas no `./mvnw verify` |
| Erros | RFC 9457 (`ProblemDetail`, `application/problem+json`) |
| Entrega | Dockerfile multi-stage, Docker Compose, GitHub Actions |
| Build | Maven 3.9+ |
| Pacote base | `br.com.pixkeys` |

**Não usar Lombok.** Entidade sem setters e DTOs como `record` devem ficar explícitos no código.

---

## 3. Melhorias para tornar o projeto mais atraente para empresas

O escopo funcional do `README.md` já é sólido. Estes itens são os que mais aparecem em vagas de backend Java e fintech, e mostram maturidade além do CRUD. Estão em ordem de custo-benefício:

### Alto impacto, baixo custo
1. **CI no GitHub Actions** com build, testes e cobertura, e badges no README (build passing, cobertura). É a primeira coisa que um recrutador técnico vê.
2. **Docker + docker-compose** (API + PostgreSQL). Quem avalia consegue rodar com um único `docker compose up`.
3. **PostgreSQL + Flyway.** Mostra que o projeto sabe lidar com um banco real e com schema versionado.
4. **Testcontainers** nos testes de integração. Testar contra o mesmo banco de produção é prática de mercado.
5. **Erros no padrão RFC 9457 (Problem Details).** O Spring 6 já suporta `ProblemDetail`: dá para manter os campos atuais (`violations`, `path`) como extensões e seguir um padrão reconhecido.
6. **Collection pronta** (arquivo `.http` ou Postman) e exemplos de request e response no Swagger com `@ExampleObject`.

### Diferenciais de domínio (fintech)
7. **Idempotência no `POST`** com o header `Idempotency-Key`. Em sistemas de pagamento, retries de rede não podem criar recursos duplicados, e isso chama muita atenção em entrevista.
8. **Titular e conta, com limite de chaves.** Seguir a ideia do DICT do Banco Central: limite de chaves por conta, diferente para pessoa física e jurídica. Isso abre espaço para adicionar o tipo `CNPJ`.
9. **Trilha de auditoria.** Uma tabela de eventos (criada, inativada) com data e autor, ou Hibernate Envers.
10. **Mascaramento de dados pessoais nas respostas de listagem** (ex.: `***.982.247-**`). Mostra preocupação com a LGPD.

### Engenharia e qualidade
11. **ArchUnit:** testes que garantem as regras da arquitetura em camadas (controller não acessa repository, entity não depende de dto, etc.).
12. **Teste de mutação com PIT.** Prova que os testes realmente detectam bugs, e não só que cobrem linhas.
13. **Observabilidade:** Micrometer + Prometheus, logs estruturados em JSON e correlation id via MDC.
14. **Segurança:** Spring Security com JWT (OAuth2 Resource Server) e escopos de leitura e escrita.
15. **Rate limiting** (Bucket4j) no endpoint de consulta por valor, que é sensível a enumeração de chaves.
16. **ADRs (Architecture Decision Records)** em `docs/adr/`, transformando as "Decisões técnicas" do README em registros versionados.
17. **Deploy público** (Render, Fly.io ou Railway) com o link do Swagger no README.

---

## 4. Fases de desenvolvimento

Cada fase termina com tudo compilando, testes verdes e um commit (ou PR) próprio. Não avance de fase com teste quebrado.

### Fase 1 — Esqueleto
- **Objetivo:** a aplicação sobe.
- **Tarefas:**
  - Criar o projeto Maven com Spring Boot 3.5 e Java 21
  - Dependências: web, data-jpa, validation, actuator, h2, springdoc, jacoco
  - `application.yml` com `spring.jpa.open-in-view: false` e perfil `dev` (console H2)
  - `OpenApiConfig` com título e versão
- **Pronto quando:** `/actuator/health` retorna `UP` e o Swagger UI abre.

### Fase 2 — Domínio e persistência
- **Objetivo:** modelo de domínio correto e persistido.
- **Tarefas:**
  - Enums `PixKeyType` e `PixKeyStatus`
  - Entidade `PixKey`: sem setters, factory method `PixKey.create(...)`, método `inactivate()`, `@Version`, `keyValue` único e não atualizável, `toString()` sem o valor da chave
  - `PixKeyRepository` com `findByKeyValue`, `existsByKeyValue` e `findAllByStatus(Pageable)`
- **Testes:** unitários da entidade; `@DataJpaTest` para a constraint única, a imutabilidade do `keyValue` e o `@Version`.

### Fase 3 — CRUD básico
- **Objetivo:** fluxo feliz funcionando de ponta a ponta.
- **Tarefas:**
  - DTOs `record`: `CreatePixKeyRequest` e `PixKeyResponse` (`inactivatedAt` omitido quando nulo)
  - `PixKeyMapper` (entidade → DTO)
  - `PixKeyService` com transações
  - `PixKeyController` com os 5 endpoints, `201` com `Location` e paginação `VIA_DTO` (`size` máximo 100, padrão `createdAt,desc`)
- **Testes:** unitários do service e do mapper.

### Fase 4 — Validações por tipo
- **Objetivo:** só entram chaves válidas.
- **Tarefas:**
  - `CpfValidator`: 11 dígitos, dígitos verificadores, rejeitar sequências repetidas
  - E-mail válido com até 77 caracteres; telefone no formato `+55` + DDD + `9XXXXXXXX`
  - `RANDOM`: o valor não pode ser enviado, e o servidor gera um UUID
  - `@ValidPixKey` + `PixKeyValidator` em nível de classe, com o erro reportado no campo `keyValue`
  - Normalização única (trim + minúsculas no e-mail), aplicada no cadastro e na busca
- **Testes:** unitários dos validadores com casos de fronteira (76/77/78 caracteres, CPFs válidos e inválidos, telefone fixo).

### Fase 5 — Regras de negócio e erros
- **Objetivo:** todo erro é previsível e segue o mesmo contrato.
- **Tarefas:**
  - Exceções de domínio: `PixKeyNotFoundException`, `DuplicatePixKeyException`, `PixKeyAlreadyInactiveException`
  - Contrato único de erro e `GlobalExceptionHandler` estendendo `ResponseEntityExceptionHandler`
    (na fase 7, o record `ApiError` deu lugar ao `ProblemDetail` da RFC 9457)
  - Unicidade em duas camadas: checagem no service e captura de `DataIntegrityViolationException` → `409`
  - `ObjectOptimisticLockingFailureException` → `409`
  - Erro inesperado → `500` com mensagem genérica (detalhe só no log)
  - Cobrir 400 (validação, JSON malformado, enum/UUID/`sort` inválido), 404 (chave e rota), 405, 415 e 409
- **Testes:** `@WebMvcTest` para cada resposta do handler.

### Fase 6 — Integração e acabamento
- **Objetivo:** escopo obrigatório completo e com qualidade comprovada.
- **Tarefas:**
  - Testes `@SpringBootTest` + MockMvc: fluxo completo, normalização de e-mail, `+` literal e `%2B` no telefone, limites de paginação, `sort` inválido
  - Gate de 80% do JaCoCo no `mvn verify`
  - Revisar os logs (nenhum CPF, e-mail ou telefone logado)
  - README final
- **Pronto quando:** `mvn verify` passa. **Aqui termina o escopo obrigatório.**

### Fase 7 — Pronto para produção (extras)
- [x] PostgreSQL + Flyway (`db/migration`, `ddl-auto: validate`), perfil `prod` com o banco via `DB_URL`,
  `DB_USERNAME` e `DB_PASSWORD`
- [x] Testcontainers nos testes de repositório e integração (`support/PostgresContainerConfig`)
- [x] Dockerfile multi-stage e `docker-compose.yml`
- [x] GitHub Actions (build, testes, cobertura, `docker build`) e badges
- [x] Erros no padrão RFC 9457: um `ProblemType` por problema, documentado em `docs/problems.md`
- [x] Observabilidade: Micrometer + Prometheus (`/actuator/prometheus`, métricas `pix.keys.*` em `PixKeyMetrics`),
  logs JSON (ECS) no `prod` e correlation id via MDC (`CorrelationIdFilter`, header `X-Correlation-Id`)

### Fase 8 — Evolução de domínio (extras)
- [x] `Idempotency-Key` no `POST` (`IdempotencyService`, tabela `idempotency_keys` na V2, validade de 24 h e limpeza
  agendada; replay com `Idempotent-Replayed: true`, `422` para conteúdo diferente e `409` para pedido concorrente)
- Titular e conta, limite de chaves por titular e tipo `CNPJ`
- Recadastro de chave inativada após o período de carência
- [x] Trilha de auditoria (`PixKeyAuditService`, tabela `pix_key_audit_events` na V3, eventos `CREATED` e
  `INACTIVATED` com `sub` do JWT e correlation id na mesma transação, `GET /{id}/audit` com o escopo `pix-keys:audit`)
- [x] Spring Security + JWT (`security/`: resource server HS256 com `JWT_SECRET`, `sub` obrigatório, escopos
  `pix-keys:read`, `pix-keys:write`, `pix-keys:audit` e `metrics:read`, 401/403 em RFC 9457, `/actuator/prometheus`
  protegido, `POST /dev/token` só no `dev`)
- Rate limiting
- ArchUnit e PIT

---

## 5. Estrutura de pastas

```
pix-key-api/
├── pom.xml
├── CLAUDE.md
├── README.md                     (especificação funcional e contrato da API)
├── Dockerfile                    (fase 7)
├── docker-compose.yml            (fase 7)
├── .github/workflows/ci.yml      (fase 7)
├── docs/problems.md              (fase 7, tipos de problema da RFC 9457)
├── docs/adr/                     (ADRs 0001-0009, índice em docs/adr/README.md)
└── src/
    ├── main/
    │   ├── java/br/com/pixkeys/
    │   │   ├── PixKeyApiApplication.java
    │   │   ├── config/           OpenApiConfig
    │   │   ├── controller/       PixKeyController (só HTTP, sem regra de negócio)
    │   │   ├── service/          PixKeyService (regras e transações)
    │   │   ├── repository/       PixKeyRepository
    │   │   ├── entity/           PixKey
    │   │   ├── enums/            PixKeyType, PixKeyStatus
    │   │   ├── dto/              CreatePixKeyRequest, PixKeyResponse
    │   │   ├── mapper/           PixKeyMapper
    │   │   ├── validation/       @ValidPixKey, PixKeyValidator, CpfValidator, KeyNormalizer
    │   │   ├── exception/        exceções de domínio, GlobalExceptionHandler, ProblemType, ProblemDetails, FieldViolation
    │   │   ├── observability/    CorrelationIdFilter, PixKeyMetrics, IdempotencyPurgeMetrics
    │   │   └── security/         SecurityConfig, Scopes, JwtSecretKey, JwtAuditContext, ProblemSecurityHandler,
    │   │                         DevToken* (só dev)
    │   └── resources/
    │       ├── application.yml
    │       ├── application-dev.yml
    │       ├── application-prod.yml
    │       └── db/migration/     V1__create_pix_keys.sql, V2__create_idempotency_keys.sql,
    │                             V3__create_pix_key_audit_events.sql (Flyway)
    └── test/java/br/com/pixkeys/
        ├── entity/               testes unitários da entidade
        ├── validation/           testes dos validadores
        ├── mapper/
        ├── service/              Mockito
        ├── repository/           @DataJpaTest + PostgreSQL (Testcontainers)
        ├── controller/           @WebMvcTest
        ├── integration/          @SpringBootTest (fluxo completo, configuração e perfis)
        └── support/              PixKeyTestFactory, PostgresContainerConfig, AuthenticatedMockMvcConfig, TestTokens,
                                  DatabaseCleanup
```

**Dependências entre camadas (sempre para baixo):**
`controller → service → repository → entity`. O controller conhece só DTOs e o service; a entidade nunca sai do service sem passar pelo mapper.

---

## 6. Comandos

Pré-requisitos: JDK 21 e Docker rodando (os testes de repositório e integração usam Testcontainers).
O Maven Wrapper (`./mvnw`, ou `mvnw.cmd` no Windows) baixa o Maven sozinho.

```bash
# Rodar a aplicação (perfil dev, com console H2)
./mvnw spring-boot:run -Dspring-boot.run.profiles=dev

# Todos os testes
./mvnw test

# Uma classe de teste
./mvnw test -Dtest=CpfValidatorTest

# Um único método de teste (classe @Nested: Externa$Interna#metodo, entre aspas simples)
./mvnw test -Dtest='PixKeyServiceImplTest$Create#rejectsDuplicate'

# Testes + relatório de cobertura + gate de 80%
./mvnw verify
# relatório: target/site/jacoco/index.html

# Build do jar
./mvnw clean package
java -jar target/pix-key-api-*.jar

# API (perfil prod) + PostgreSQL
docker compose up --build
```

| Recurso | URL |
|---|---|
| API | http://localhost:8080/api/v1/pix-keys |
| Swagger UI (desligado no `prod`) | http://localhost:8080/swagger-ui.html |
| Console H2 (dev) | http://localhost:8080/h2-console — JDBC `jdbc:h2:mem:pixdb`, usuário `sa`, senha vazia |
| Health | http://localhost:8080/actuator/health |
| Métricas (token com `metrics:read`) | http://localhost:8080/actuator/prometheus |
| Token local (só `dev`) | `POST` http://localhost:8080/dev/token — cole o `accessToken` no Authorize do Swagger |

---

## 7. Convenções de código

### Idioma
- **Código em inglês:** classes, métodos, variáveis, campos JSON, enums.
- **Mensagens para o usuário da API em português:** mensagens de validação e de erro (ex.: `"CPF inválido: informe 11 dígitos numéricos válidos"`).
- Commits em português, no imperativo e com prefixo do Conventional Commits: `feat:`, `fix:`, `test:`, `refactor:`, `docs:`, `chore:`. Ex.: `feat: adiciona validação de CPF`.

### Nomenclatura
- Classes por papel: `*Controller`, `*Service`, `*Repository`, `*Mapper`, `*Validator`, `*Exception`.
- DTOs: `*Request` para entrada e `*Response` para saída, sempre como `record`.
- Testes: `<Classe>Test` (unitário e fatia) e `<Fluxo>IT` ou pacote `integration/` (integração).
- Métodos de teste descrevem o comportamento: `shouldReturn409WhenKeyAlreadyExists`. Use `@DisplayName` em português quando ajudar a leitura.

### Entidade e DTOs
- Entidade **sem setters**: o estado só muda por métodos de comportamento (`inactivate()`), e a criação passa por factory method.
- Construtor sem argumentos `protected` (exigência do JPA).
- `equals`/`hashCode` baseados no `id`. `toString()` **nunca** inclui `keyValue`.
- A entidade **nunca** é exposta no controller.

### Camadas
- Controller: só recebe, valida (`@Valid`), delega e monta a resposta HTTP. Nenhum `if` de regra de negócio.
- Service: regras de negócio, `@Transactional` (com `readOnly = true` nas leituras), lança exceções de domínio.
- Exceções de domínio não carregam status HTTP. O mapeamento para status fica só no `GlobalExceptionHandler`.
- Injeção por construtor, com campos `final`. Nunca `@Autowired` em campo.

### Dados pessoais
- Nunca logar `keyValue`, CPF, e-mail ou telefone. Logue apenas `id` e `keyType`.
- Mensagens de erro não ecoam o valor enviado.
- O `500` retorna mensagem genérica; o stack trace vai só para o log.
- **Risco residual na rota `/by-key/{keyValue}`:** o valor da chave viaja na URL. O `GlobalExceptionHandler`
  mascara o path (`/by-key/***`) nos logs e no corpo dos erros, mas nada fora dele passa por essa máscara.
  Por isso:
  - Não ligue `DEBUG`/`TRACE` em `org.springframework.web` (nem `logging.level.web`) fora da máquina local:
    o `DispatcherServlet` passa a logar a URI completa de cada requisição.
  - Não ative o access log do Tomcat (`server.tomcat.accesslog.enabled`) sem um padrão que omita a URI
    ou um filtro que mascare `/by-key/`. O padrão `common` grava a linha da requisição com o valor.
  - O mesmo vale para proxies, gateways e ferramentas de APM/tracing que registram a URL (fase 7).
  - Ao adicionar logs, filtros ou interceptors que leiam a URI, reutilize a máscara e cubra com teste
    (veja `PixKeyControllerTest.PersonalData`, que captura o log com `OutputCaptureExtension`).
  - Todo `ProblemDetail` precisa sair com `instance` preenchido com o path mascarado. Se ficar nulo, o
    Spring MVC o completa com a URI original, com o valor da chave. Pelo mesmo motivo, o `detail` que o
    Spring monta para as exceções dele é descartado (o de rota inexistente repete a URI).
- A `Idempotency-Key` guarda só o id da chave PIX criada, nunca o corpo do pedido: a repetição é comparada com a
  própria chave (tipo e valor normalizado).
- Toda rota da API exige JWT; só health, info, Swagger/OpenAPI e o console H2 (dev) são públicos. Rota nova nasce
  protegida (`anyRequest().authenticated()`): ao criar uma rota pública, libere-a explicitamente no `SecurityConfig`
  e cubra com teste no `SecurityTest`.
- Os 401/403 nascem nos filtros do Spring Security, fora do `GlobalExceptionHandler`: o `ProblemSecurityHandler`
  usa o mesmo `ProblemDetails` (máscara do path e `instance`). Nunca ecoe o token nem o motivo técnico da recusa.
- Testes de comportamento da API importam `AuthenticatedMockMvcConfig` (token com todos os escopos); regras de acesso
  ficam no `SecurityTest`, com tokens assinados de verdade (`TestTokens`).
- Métricas nunca levam o valor da chave como tag (dado pessoal e cardinalidade). As métricas HTTP usam o
  template da rota, não a URI real.
- O correlation id só aceita UUID no header `X-Correlation-Id`: valor livre permitiria gravar dado pessoal ou
  linhas falsas no log.
- Testes que leem o formato do log (texto x JSON) não funcionam na suíte: o Logback é inicializado uma vez por
  JVM. Verifique a configuração no teste e o formato real rodando a imagem.
- O `SqlExceptionHelper` do Hibernate fica em `OFF`: ele logava a mensagem do banco, que traz o valor
  duplicado na violação da constraint única.

### Testes
- Padrão Arrange / Act / Assert (ou given / when / then), com AssertJ (`assertThat`), não `assertEquals`.
- Toda regra de negócio nova vem com teste. Todo bug corrigido vem com um teste que o reproduz.
- Use o teste mais barato que prove o comportamento: unitário > fatia (`@DataJpaTest`, `@WebMvcTest`) > `@SpringBootTest`.
- A cobertura não pode cair abaixo de 80%.

### Estilo
- Indentação de 4 espaços, linhas de até 120 caracteres.
- Prefira `var` só quando o tipo for óbvio pelo lado direito.
- Sem código comentado e sem `System.out`. Use SLF4J (`private static final Logger log = LoggerFactory.getLogger(...)`).
- Comentários só para explicar **por quê**, nunca o quê.

### Regras para o Claude
- Leia o `README.md` (e o `docs/problems.md`, para erros) antes de mudar comportamento da API: ele é a fonte da verdade do contrato. Ao mudar o contrato, atualize-o no mesmo commit.
- Trabalhe uma fase por vez, na ordem da seção 4, e rode `./mvnw verify` antes de considerar uma fase concluída.
- Não adicione dependências fora da stack sem perguntar.
- Não faça commit nem push sem pedido explícito.
