package br.com.pixkeys.integration;

import br.com.pixkeys.support.AuthenticatedMockMvcConfig;
import br.com.pixkeys.support.DatabaseCleanup;
import br.com.pixkeys.support.PostgresContainerConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sobe a aplicação inteira (controller → service → JPA → PostgreSQL via Testcontainers), sem mocks.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfig.class, AuthenticatedMockMvcConfig.class})
@ActiveProfiles("test")
class PixKeyIntegrationTest {

    private static final String BASE = "/api/v1/pix-keys";
    private static final String OTHER_CPF = "11144477735";
    private static final String PHONE = "+5521987654321";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        // Os requests do MockMvc commitam de verdade, então o isolamento é feito aqui.
        DatabaseCleanup.deleteAll(jdbc);
    }

    private String createKey(String json) throws Exception {
        String body = mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }

    private static String cpfJson(String cpf) {
        return "{\"keyType\":\"CPF\",\"keyValue\":\"" + cpf + "\"}";
    }

    @Test
    @DisplayName("fluxo completo: criar → buscar → listar → inativar → conflito → listar inativas")
    void fullLifecycle() throws Exception {
        String id = createKey(cpfJson(VALID_CPF));

        mockMvc.perform(get(BASE + "/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keyValue").value(VALID_CPF))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        mockMvc.perform(get(BASE + "/by-key/" + VALID_CPF))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id));

        mockMvc.perform(get(BASE).param("status", "ACTIVE"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].id", hasItem(id)));

        mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("INACTIVE"))
                .andExpect(jsonPath("$.inactivatedAt").exists());

        mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", containsString("já está inativa")));

        mockMvc.perform(get(BASE).param("status", "INACTIVE"))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].id").value(id));

        mockMvc.perform(get(BASE).param("status", "ACTIVE"))
                .andExpect(jsonPath("$.content", hasSize(0)));
    }

    @Test
    @DisplayName("201 devolve Location apontando para o recurso criado")
    void locationHeaderPointsToCreatedResource() throws Exception {
        String location = mockMvc.perform(post(BASE)
                        .contentType(MediaType.APPLICATION_JSON).content(cpfJson(VALID_CPF)))
                .andExpect(status().isCreated())
                .andExpect(header().exists("Location"))
                .andReturn().getResponse().getHeader("Location");

        mockMvc.perform(get(URI.create(location))).andExpect(status().isOk());
    }

    @Test
    @DisplayName("chave RANDOM: o servidor gera um UUID")
    void randomKeyIsGeneratedByServer() throws Exception {
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content("{\"keyType\":\"RANDOM\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keyValue", matchesPattern(
                        "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")));
    }

    @Test
    @DisplayName("e-mail é normalizado: duplicidade e busca ignoram maiúsculas/minúsculas")
    void emailIsCaseInsensitive() throws Exception {
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyType\":\"EMAIL\",\"keyValue\":\"Ana@Exemplo.com\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keyValue").value("ana@exemplo.com"));

        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyType\":\"EMAIL\",\"keyValue\":\"ANA@EXEMPLO.COM\"}"))
                .andExpect(status().isConflict());

        mockMvc.perform(get(BASE + "/by-key/ANA@exemplo.com"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keyValue").value("ana@exemplo.com"));
    }

    @Test
    @DisplayName("duplicidade: segundo cadastro do mesmo CPF retorna 409")
    void duplicateCpfReturnsConflict() throws Exception {
        createKey(cpfJson(VALID_CPF));

        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(cpfJson(VALID_CPF)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail", not(containsString(VALID_CPF))));
    }

    @Test
    @DisplayName("telefone: '+' literal e '%2B' encontram a mesma chave")
    void phoneIsFoundWithLiteralAndEncodedPlus() throws Exception {
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyType\":\"PHONE\",\"keyValue\":\"" + PHONE + "\"}"))
                .andExpect(status().isCreated());

        mockMvc.perform(get(URI.create(BASE + "/by-key/" + PHONE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keyValue").value(PHONE));

        mockMvc.perform(get(URI.create(BASE + "/by-key/%2B5521987654321")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keyValue").value(PHONE));
    }

    @Test
    @DisplayName("validação ponta a ponta: CPF inválido retorna 400 e nada é gravado")
    void invalidCpfIsRejectedAndNotPersisted() throws Exception {
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(cpfJson("52998224726")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations[0].field").value("keyValue"));

        mockMvc.perform(get(BASE)).andExpect(jsonPath("$.page.totalElements").value(0));
    }

    @Test
    @DisplayName("paginação: size=1 com duas chaves devolve duas páginas")
    void paginatesResults() throws Exception {
        createKey(cpfJson(VALID_CPF));
        createKey(cpfJson(OTHER_CPF));

        mockMvc.perform(get(BASE).param("page", "0").param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.page.totalPages").value(2));
    }

    @Test
    @DisplayName("limite de página: size acima do máximo é reduzido para 100")
    void sizeAboveLimitIsCapped() throws Exception {
        // Não há limite manual no controller: quem corta é o spring.data.web.pageable.max-page-size.
        // Se voltar a dar 1000, algo (ex.: @EnableSpringDataWebSupport) desligou a autoconfiguração do Boot.
        mockMvc.perform(get(BASE).param("size", "1000"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(100));
    }

    @Test
    @DisplayName("paginação padrão: sem parâmetros, página 0 com 10 itens no formato content + page")
    void defaultPaging() throws Exception {
        mockMvc.perform(get(BASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content").isArray())
                .andExpect(jsonPath("$.page.number").value(0))
                .andExpect(jsonPath("$.page.size").value(10))
                .andExpect(jsonPath("$.pageable").doesNotExist());
    }

    @Test
    @DisplayName("normalização ponta a ponta: espaços e maiúsculas somem no cadastro e na busca")
    void keyValueIsNormalizedOnCreateAndSearch() throws Exception {
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(cpfJson("  " + VALID_CPF + " ")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keyValue").value(VALID_CPF));

        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyType\":\"EMAIL\",\"keyValue\":\"  Ana@Exemplo.COM \"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.keyValue").value("ana@exemplo.com"));

        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(cpfJson(VALID_CPF)))
                .andExpect(status().isConflict());

        mockMvc.perform(get(URI.create(BASE + "/by-key/%20" + VALID_CPF + "%20")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keyValue").value(VALID_CPF));

        mockMvc.perform(get(URI.create(BASE + "/by-key/%20ANA@exemplo.com")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.keyValue").value("ana@exemplo.com"));
    }

    @Test
    @DisplayName("400: ordenação por propriedade inexistente (em vez de 500)")
    void invalidSortReturnsBadRequest() throws Exception {
        mockMvc.perform(get(BASE).param("sort", "naoExiste,asc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail", containsString("naoExiste")));
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    @DisplayName("dados pessoais: nenhum CPF, e-mail ou telefone aparece no log nem nos erros, ponta a ponta")
    void keyValuesNeverAppearInLogsOrErrors(CapturedOutput output) throws Exception {
        String email = "ana@exemplo.com";
        String emailJson = "{\"keyType\":\"EMAIL\",\"keyValue\":\"" + email + "\"}";

        createKey(emailJson);

        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(emailJson))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.instance").value(BASE));

        mockMvc.perform(get(BASE + "/by-key/" + email))
                .andExpect(status().isOk());

        mockMvc.perform(get(BASE + "/by-key/" + OTHER_CPF))
                .andExpect(status().isNotFound())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Chave PIX não encontrada"))
                .andExpect(jsonPath("$.instance").value(BASE + "/by-key/***"))
                .andExpect(content().string(not(containsString(OTHER_CPF))));

        mockMvc.perform(get(URI.create(BASE + "/by-key/%2B5521987654321")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.instance").value(BASE + "/by-key/***"));

        assertThat(output.getAll())
                .contains("path=" + BASE + "/by-key/***")
                .doesNotContain(email, OTHER_CPF, "5521987654321");
    }

    @Test
    @DisplayName("404: id inexistente retorna Problem Details com o instance")
    void unknownIdReturnsNotFound() throws Exception {
        UUID id = UUID.randomUUID();

        mockMvc.perform(get(BASE + "/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.instance").value(BASE + "/" + id))
                .andExpect(jsonPath("$.detail", containsString(id.toString())));
    }
}
