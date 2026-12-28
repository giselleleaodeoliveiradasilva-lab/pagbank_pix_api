package br.com.pixkeys.integration;

import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyType;
import br.com.pixkeys.observability.CorrelationIdFilter;
import br.com.pixkeys.repository.PixKeyRepository;
import br.com.pixkeys.service.PixKeyAuditService;
import br.com.pixkeys.support.AuthenticatedMockMvcConfig;
import br.com.pixkeys.support.DatabaseCleanup;
import br.com.pixkeys.support.PostgresContainerConfig;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.IllegalTransactionStateException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trilha de auditoria de ponta a ponta, contra o PostgreSQL. O AuthenticatedMockMvcConfig autentica com o sub
 * padrão do spring-security-test ("user"); o sub de um token assinado de verdade é coberto no SecurityTest.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfig.class, AuthenticatedMockMvcConfig.class})
@ActiveProfiles("test")
class PixKeyAuditIntegrationTest {

    private static final String BASE = "/api/v1/pix-keys";
    private static final String CPF_JSON = "{\"keyType\":\"CPF\",\"keyValue\":\"" + VALID_CPF + "\"}";
    private static final String PROBLEMS =
            "https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/blob/main/docs/problems.md#";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PixKeyRepository pixKeys;

    @Autowired
    private PixKeyAuditService auditService;

    @BeforeEach
    void cleanDatabase() {
        DatabaseCleanup.deleteAll(jdbc);
    }

    private String create(UUID correlationId) throws Exception {
        return mockMvc.perform(post(BASE).header(CorrelationIdFilter.HEADER, correlationId.toString())
                        .contentType(MediaType.APPLICATION_JSON).content(CPF_JSON))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private int auditRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM pix_key_audit_events", Integer.class);
    }

    @Test
    @DisplayName("criar e inativar gravam CREATED e INACTIVATED com autor, correlation id e o instante da operação")
    void lifecycleIsAudited() throws Exception {
        UUID createCorrelation = UUID.randomUUID();
        UUID inactivateCorrelation = UUID.randomUUID();
        String created = create(createCorrelation);
        String id = JsonPath.read(created, "$.id");
        String inactivated = mockMvc.perform(patch(BASE + "/{id}/inactivate", id)
                        .header(CorrelationIdFilter.HEADER, inactivateCorrelation.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        mockMvc.perform(get(BASE + "/{id}/audit", id))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].pixKeyId").value(id))
                .andExpect(jsonPath("$[0].eventType").value("CREATED"))
                .andExpect(jsonPath("$[0].actorSub").value("user"))
                .andExpect(jsonPath("$[0].correlationId").value(createCorrelation.toString()))
                .andExpect(jsonPath("$[0].occurredAt").value((String) JsonPath.read(created, "$.createdAt")))
                .andExpect(jsonPath("$[1].eventType").value("INACTIVATED"))
                .andExpect(jsonPath("$[1].correlationId").value(inactivateCorrelation.toString()))
                .andExpect(jsonPath("$[1].occurredAt")
                        .value((String) JsonPath.read(inactivated, "$.inactivatedAt")))
                .andExpect(content().string(not(containsString(VALID_CPF))));
    }

    @Test
    @DisplayName("a tabela guarda só referências: nenhuma coluna tem o valor da chave")
    void tableHasNoPersonalData() throws Exception {
        String id = JsonPath.read(create(UUID.randomUUID()), "$.id");
        mockMvc.perform(patch(BASE + "/{id}/inactivate", id)).andExpect(status().isOk());

        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM pix_key_audit_events");

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0).keySet()).containsExactlyInAnyOrder(
                "id", "pix_key_id", "event_type", "actor_sub", "correlation_id", "occurred_at");
        assertThat(rows).flatExtracting(Map::values)
                .allSatisfy(value -> assertThat(String.valueOf(value)).doesNotContain(VALID_CPF));
    }

    @Test
    @DisplayName("replay da Idempotency-Key, cadastro duplicado e inativação repetida não gravam eventos")
    void rejectedOrRepeatedOperationsAreNotAudited() throws Exception {
        UUID idempotencyKey = UUID.randomUUID();
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post(BASE).header("Idempotency-Key", idempotencyKey.toString())
                            .contentType(MediaType.APPLICATION_JSON).content(CPF_JSON))
                    .andExpect(status().isCreated());
        }
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(CPF_JSON))
                .andExpect(status().isConflict());
        assertThat(auditRows()).isEqualTo(1);

        UUID id = pixKeys.findByKeyValue(VALID_CPF).orElseThrow().getId();
        mockMvc.perform(patch(BASE + "/{id}/inactivate", id)).andExpect(status().isOk());
        mockMvc.perform(patch(BASE + "/{id}/inactivate", id)).andExpect(status().isConflict());
        assertThat(auditRows()).isEqualTo(2);
    }

    @Test
    @DisplayName("chave inexistente: 404 pix-key-not-found")
    void unknownKeyIs404() throws Exception {
        mockMvc.perform(get(BASE + "/{id}/audit", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "pix-key-not-found"));
    }

    @Test
    @DisplayName("id fora do formato UUID: 400 invalid-parameter")
    void invalidIdIs400() throws Exception {
        mockMvc.perform(get(BASE + "/{id}/audit", "nao-e-uuid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"));
    }

    @Test
    @DisplayName("gravar um evento fora de uma transação é recusado (MANDATORY), e nada é gravado")
    void recordingOutsideTransactionIsRejected() {
        PixKey key = pixKeys.saveAndFlush(PixKey.create(PixKeyType.RANDOM, UUID.randomUUID().toString()));

        assertThatThrownBy(() -> auditService.recordCreated(key))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThat(auditRows()).isZero();
    }
}
