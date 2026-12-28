package br.com.pixkeys.integration;

import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.repository.IdempotencyKeyRepository;
import br.com.pixkeys.repository.PixKeyRepository;
import br.com.pixkeys.service.AuditContext;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A operação e o evento de auditoria são uma coisa só (ACID): se o evento não pode ser gravado, a operação inteira é
 * desfeita no PostgreSQL. A falha é simulada no autor do evento, que é lido depois de a chave já ter ido ao banco
 * (saveAndFlush): o rollback desfaz um INSERT que de fato aconteceu.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfig.class, AuthenticatedMockMvcConfig.class})
@ActiveProfiles("test")
class AuditAtomicityIntegrationTest {

    private static final String BASE = "/api/v1/pix-keys";
    private static final String CPF_JSON = "{\"keyType\":\"CPF\",\"keyValue\":\"" + VALID_CPF + "\"}";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private PixKeyRepository pixKeys;

    @Autowired
    private IdempotencyKeyRepository idempotencyKeys;

    @MockitoBean
    private AuditContext auditContext;

    @BeforeEach
    void cleanDatabase() {
        DatabaseCleanup.deleteAll(jdbc);
    }

    private int auditRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM pix_key_audit_events", Integer.class);
    }

    @Test
    @DisplayName("cadastro: falha na auditoria desfaz a chave e a reserva da Idempotency-Key (500, nada gravado)")
    void creationIsRolledBackWhenAuditFails() throws Exception {
        when(auditContext.actorSubject()).thenThrow(new IllegalStateException("audit unavailable"));

        mockMvc.perform(post(BASE).header("Idempotency-Key", UUID.randomUUID().toString())
                        .contentType(MediaType.APPLICATION_JSON).content(CPF_JSON))
                .andExpect(status().isInternalServerError());

        assertThat(pixKeys.count()).isZero();
        assertThat(idempotencyKeys.count()).isZero();
        assertThat(auditRows()).isZero();
    }

    @Test
    @DisplayName("inativação: falha na auditoria mantém a chave ativa e só o evento CREATED")
    void inactivationIsRolledBackWhenAuditFails() throws Exception {
        when(auditContext.actorSubject()).thenReturn("operator-42");
        String body = mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(CPF_JSON))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        UUID id = UUID.fromString(JsonPath.read(body, "$.id"));

        when(auditContext.actorSubject()).thenThrow(new IllegalStateException("audit unavailable"));
        mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                .andExpect(status().isInternalServerError());

        assertThat(pixKeys.findById(id)).get()
                .satisfies(key -> {
                    assertThat(key.getStatus()).isEqualTo(PixKeyStatus.ACTIVE);
                    assertThat(key.getInactivatedAt()).isNull();
                });
        assertThat(auditRows()).isEqualTo(1);
    }
}
