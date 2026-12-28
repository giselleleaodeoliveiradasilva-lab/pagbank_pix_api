package br.com.pixkeys.integration;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** O emissor de tokens do perfil dev, usado de ponta a ponta: o token gerado é aceito pela própria API. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class DevTokenTest {

    private static final String BASE = "/api/v1/pix-keys";

    @Autowired
    private MockMvc mockMvc;

    private String issue(String body) throws Exception {
        var request = post("/dev/token");
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        String response = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return "Bearer " + JsonPath.read(response, "$.accessToken");
    }

    @Test
    @DisplayName("sem corpo: token Bearer com todos os escopos e validade de 1 hora")
    void defaultTokenHasAllScopes() throws Exception {
        mockMvc.perform(post("/dev/token"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresInSeconds").value(3600))
                .andExpect(jsonPath("$.scope").value("pix-keys:read pix-keys:write metrics:read pix-keys:audit"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    @DisplayName("o token gerado é aceito pela API, respeitando os escopos pedidos")
    void issuedTokenWorksWithRequestedScopes() throws Exception {
        String readOnly = issue("{\"scopes\":[\"pix-keys:read\"]}");

        mockMvc.perform(get(BASE).header(HttpHeaders.AUTHORIZATION, readOnly))
                .andExpect(status().isOk());
        mockMvc.perform(post(BASE).header(HttpHeaders.AUTHORIZATION, readOnly)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"keyType\":\"RANDOM\"}"))
                .andExpect(status().isForbidden());

        String all = issue(null);
        mockMvc.perform(post(BASE).header(HttpHeaders.AUTHORIZATION, all)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"keyType\":\"RANDOM\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    @DisplayName("escopo desconhecido: 400 de validação")
    void unknownScopeIsRejected() throws Exception {
        mockMvc.perform(post("/dev/token")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"scopes\":[\"admin\"]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].message").value(
                        "Escopo desconhecido. Use pix-keys:read, pix-keys:write, metrics:read ou pix-keys:audit"));
    }

    /*
     * O MockMvc só chama o DispatcherServlet, e não o servlet do console H2: aqui se verifica que a segurança deixa
     * a requisição passar sem token. O console em si é conferido rodando a aplicação no perfil dev.
     */
    @Test
    @DisplayName("o console H2 não exige token no dev")
    void h2ConsoleIsNotBlockedBySecurity() throws Exception {
        int status = mockMvc.perform(get("/h2-console/")).andReturn().getResponse().getStatus();

        assertThat(status).isNotIn(401, 403);
    }
}
