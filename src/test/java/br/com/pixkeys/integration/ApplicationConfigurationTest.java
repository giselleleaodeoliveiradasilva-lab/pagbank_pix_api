package br.com.pixkeys.integration;

import br.com.pixkeys.security.Scopes;
import br.com.pixkeys.support.TestTokens;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Guarda as chaves de configuração que nenhum outro teste cobre, para que mudanças de formato
 * (ex.: .properties → .yml) ou de versão do Boot não as percam em silêncio.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ApplicationConfigurationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext context;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @DisplayName("actuator: health responde UP sem expor detalhes dos componentes")
    void healthIsUpWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    @DisplayName("actuator: só health, info e prometheus ficam expostos (env e beans, não)")
    void onlyHealthAndInfoAreExposed() throws Exception {
        // Com um token de todos os escopos: sem token, o 401 viria antes e esconderia se o endpoint existe.
        String token = TestTokens.bearer(Scopes.ALL.toArray(String[]::new));
        mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
        mockMvc.perform(get("/actuator/env").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/actuator/beans").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("OpenAPI em /v3/api-docs com o título da API")
    void openApiDocsAreServed() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("PIX Key API"));
    }

    @Test
    @DisplayName("Swagger UI em /swagger-ui.html")
    void swaggerUiIsServed() throws Exception {
        mockMvc.perform(get("/swagger-ui.html"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", containsString("swagger-ui")));
    }

    @Test
    @DisplayName("open-in-view desligado: nenhuma consulta escondida na camada web")
    void openInViewIsDisabled() {
        assertThat(context.getBeansOfType(OpenEntityManagerInViewInterceptor.class)).isEmpty();
    }

    @Test
    @DisplayName("datas saem em ISO-8601, não como número")
    void datesAreSerializedAsIsoStrings() throws Exception {
        assertThat(objectMapper.writeValueAsString(Instant.parse("2026-10-12T14:03:21.512Z")))
                .isEqualTo("\"2026-10-12T14:03:21.512Z\"");
    }
}
