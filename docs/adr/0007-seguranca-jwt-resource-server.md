# ADR 0007 — Segurança com JWT (OAuth2 Resource Server) e escopos

- **Status:** Aceito
- **Data:** 2026-12-04

## Contexto

A API ficava aberta: qualquer um podia cadastrar, inativar ou consultar chaves, e o `/actuator/prometheus` expunha
as métricas sem autenticação. Em produção, a identidade normalmente vem de um provedor externo (Keycloak, Auth0,
Cognito), e a API só precisa validar o token.

## Decisão

- A API é um *resource server* OAuth2 (`spring-boot-starter-oauth2-resource-server`), stateless, sem sessão e sem
  CSRF (não há cookies).
- Tokens JWT assinados com HMAC (HS256). A chave vem de `JWT_SECRET`, obrigatória no `prod` e com pelo menos 32 bytes,
  validados na inicialização.
- Autorização por escopo: `pix-keys:read` (GET), `pix-keys:write` (POST e PATCH) e `metrics:read`
  (`/actuator/prometheus`). Health, info, Swagger/OpenAPI (fora do `prod`) e console H2 (`dev`) são públicos.
  Qualquer outra rota exige token, para que nenhuma rota nova nasça pública.
- 401 e 403 saem no mesmo formato RFC 9457 do resto da API (veja o [ADR 0004](0004-erros-rfc-9457.md)).
- A API não emite tokens em produção. No perfil `dev`, `POST /dev/token` gera tokens locais para testar pelo Swagger.

## Consequências

- Endpoints de escrita e de métricas deixam de ser públicos; o Prometheus passa a enviar um bearer token no scrape.
- HS256 usa uma chave compartilhada: quem valida também poderia assinar. Com um provedor de identidade real, o passo
  natural é trocar para RS256 com JWKS (`spring.security.oauth2.resourceserver.jwt.jwk-set-uri`), sem mudar as regras
  de acesso.
- Os testes de comportamento usam um token de teste com todos os escopos; as regras de acesso têm testes próprios,
  com tokens assinados de verdade.
- Rate limiting no `/by-key/` (contra enumeração de chaves) continua pendente.
