package br.com.pixkeys.integration;

import br.com.pixkeys.security.Scopes;
import br.com.pixkeys.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regras de acesso com tokens assinados de verdade, passando pela validação real do resource server.
 * Sem perfil (H2): as regras são as mesmas em todos os perfis.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@ExtendWith(OutputCaptureExtension.class)
class SecurityTest {

    private static final String BASE = "/api/v1/pix-keys";
    private static final String PROBLEMS =
            "https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/blob/main/docs/problems.md#";
    private static final String CPF_JSON = "{\"keyType\":\"CPF\",\"keyValue\":\"" + VALID_CPF + "\"}";

    @Autowired
    private MockMvc mockMvc;

    @Nested
    @DisplayName("401: sem token ou com token inválido")
    class Unauthenticated {

        @Test
        @DisplayName("sem token: 401 em RFC 9457, com WWW-Authenticate: Bearer e correlationId")
        void missingToken() throws Exception {
            mockMvc.perform(get(BASE))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, startsWith("Bearer")))
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "unauthorized"))
                    .andExpect(jsonPath("$.title").value("Não autenticado"))
                    .andExpect(jsonPath("$.status").value(401))
                    .andExpect(jsonPath("$.instance").value(BASE))
                    .andExpect(jsonPath("$.correlationId").isNotEmpty());
        }

        @Test
        @DisplayName("token malformado, vencido ou assinado com outra chave: 401")
        void invalidTokens() throws Exception {
            String[] invalid = {
                    "Bearer nao-e-um-jwt",
                    TestTokens.expiredBearer(Scopes.PIX_KEYS_READ),
                    TestTokens.bearerSignedWith("outra-chave-com-mais-de-32-bytes-0123456789", Scopes.PIX_KEYS_READ)
            };
            for (String token : invalid) {
                mockMvc.perform(get(BASE).header(HttpHeaders.AUTHORIZATION, token))
                        .andExpect(status().isUnauthorized())
                        .andExpect(jsonPath("$.type").value(PROBLEMS + "unauthorized"));
            }
        }

        @Test
        @DisplayName("token sem sub: 401, porque não haveria autor para a trilha de auditoria")
        void tokenWithoutSubject() throws Exception {
            mockMvc.perform(post(BASE).header(HttpHeaders.AUTHORIZATION,
                                    TestTokens.bearerWithoutSubject(Scopes.PIX_KEYS_WRITE))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"keyType\":\"RANDOM\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "unauthorized"));
        }

        @Test
        @DisplayName("POST sem token é barrado antes do controller")
        void postWithoutToken() throws Exception {
            mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(CPF_JSON))
                    .andExpect(status().isUnauthorized())
                    .andExpect(header().doesNotExist(HttpHeaders.LOCATION));
        }

        @Test
        @DisplayName("/by-key/{cpf} sem token: o CPF não aparece no corpo, no instance nem no log")
        void byKeyDoesNotLeakValue(CapturedOutput output) throws Exception {
            mockMvc.perform(get(BASE + "/by-key/" + VALID_CPF))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.instance").value(BASE + "/by-key/***"))
                    .andExpect(content().string(not(containsString(VALID_CPF))));

            assertThat(output.getAll()).doesNotContain(VALID_CPF);
        }

        @Test
        @DisplayName("rota que não existe também exige token: nenhuma rota nasce pública")
        void unknownRouteRequiresToken() throws Exception {
            mockMvc.perform(get("/qualquer-coisa")).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("escopos")
    class ScopeRules {

        @Test
        @DisplayName("pix-keys:read lista e consulta, mas não cadastra nem inativa (403)")
        void readScope() throws Exception {
            String token = TestTokens.bearer(Scopes.PIX_KEYS_READ);

            mockMvc.perform(get(BASE).header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isOk());
            mockMvc.perform(post(BASE).header(HttpHeaders.AUTHORIZATION, token)
                            .contentType(MediaType.APPLICATION_JSON).content(CPF_JSON))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "forbidden"))
                    .andExpect(jsonPath("$.title").value("Acesso negado"))
                    .andExpect(jsonPath("$.instance").value(BASE));
            mockMvc.perform(patch(BASE + "/{id}/inactivate", UUID.randomUUID())
                            .header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("pix-keys:write cadastra e inativa, mas não lista (403)")
        void writeScope() throws Exception {
            String token = TestTokens.bearer(Scopes.PIX_KEYS_WRITE);

            mockMvc.perform(post(BASE).header(HttpHeaders.AUTHORIZATION, token)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"keyType\":\"RANDOM\"}"))
                    .andExpect(status().isCreated());
            mockMvc.perform(get(BASE).header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("trilha de auditoria: só pix-keys:audit; o autor gravado é o sub do token assinado")
        void auditScope() throws Exception {
            String created = mockMvc.perform(post(BASE)
                            .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(Scopes.PIX_KEYS_WRITE))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"keyType\":\"RANDOM\"}"))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            String id = JsonPath.read(created, "$.id");
            String audit = TestTokens.bearer(Scopes.PIX_KEYS_AUDIT);

            mockMvc.perform(get(BASE + "/{id}/audit", id)
                            .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(Scopes.PIX_KEYS_READ)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "forbidden"));
            mockMvc.perform(get(BASE + "/{id}/audit", id).header(HttpHeaders.AUTHORIZATION, audit))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].eventType").value("CREATED"))
                    .andExpect(jsonPath("$[0].actorSub").value(TestTokens.SUBJECT));
            mockMvc.perform(get(BASE + "/{id}", id).header(HttpHeaders.AUTHORIZATION, audit))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get(BASE + "/{id}/audit", id))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("token válido em método não suportado: segue para o 405 de sempre")
        void authenticatedUnsupportedMethod() throws Exception {
            mockMvc.perform(delete(BASE + "/{id}", UUID.randomUUID())
                            .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(Scopes.PIX_KEYS_WRITE)))
                    .andExpect(status().isMethodNotAllowed());
        }
    }

    @Nested
    @DisplayName("actuator e documentação")
    class PublicAndOperational {

        @Test
        @DisplayName("health, info e a documentação OpenAPI são públicos")
        void publicEndpoints() throws Exception {
            mockMvc.perform(get("/actuator/health")).andExpect(status().isOk());
            mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
            mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.components.securitySchemes.bearerAuth.scheme").value("bearer"));
        }

        @Test
        @DisplayName("/actuator/prometheus exige o escopo metrics:read")
        void prometheusRequiresMetricsScope() throws Exception {
            mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isUnauthorized());
            mockMvc.perform(get("/actuator/prometheus")
                            .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(Scopes.PIX_KEYS_READ)))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/actuator/prometheus")
                            .header(HttpHeaders.AUTHORIZATION, TestTokens.bearer(Scopes.METRICS_READ)))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("pix_keys_registrations_total")));
        }

        @Test
        @DisplayName("fora do perfil dev, POST /dev/token não existe (404)")
        void noDevTokenOutsideDev() throws Exception {
            mockMvc.perform(post("/dev/token")).andExpect(status().isNotFound());
        }
    }
}
