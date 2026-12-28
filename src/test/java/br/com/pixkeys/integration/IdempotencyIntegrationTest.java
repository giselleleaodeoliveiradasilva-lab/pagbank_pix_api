package br.com.pixkeys.integration;

import br.com.pixkeys.entity.IdempotencyKey;
import br.com.pixkeys.repository.IdempotencyKeyRepository;
import br.com.pixkeys.repository.PixKeyRepository;
import br.com.pixkeys.service.IdempotencyService;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Idempotency-Key de ponta a ponta, contra o PostgreSQL: o comportamento de concorrência depende dos locks e da
 * chave primária do banco real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({PostgresContainerConfig.class, AuthenticatedMockMvcConfig.class})
@ActiveProfiles("test")
class IdempotencyIntegrationTest {

    private static final String BASE = "/api/v1/pix-keys";
    private static final String OTHER_CPF = "11144477735";
    private static final String PROBLEMS =
            "https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/blob/main/docs/problems.md#";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PixKeyRepository pixKeys;

    @Autowired
    private IdempotencyKeyRepository idempotencyKeys;

    @Autowired
    private IdempotencyService idempotencyService;

    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void cleanDatabase() {
        DatabaseCleanup.deleteAll(jdbc);
    }

    private static String cpfJson(String cpf) {
        return "{\"keyType\":\"CPF\",\"keyValue\":\"" + cpf + "\"}";
    }

    private MockHttpServletResponse postWithKey(UUID idempotencyKey, String json) throws Exception {
        return mockMvc.perform(post(BASE)
                        .header("Idempotency-Key", idempotencyKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andReturn().getResponse();
    }

    @Test
    @DisplayName("retry com a mesma Idempotency-Key devolve a mesma chave com Idempotent-Replayed, sem novo cadastro")
    void retryReturnsSameKey() throws Exception {
        UUID idempotencyKey = UUID.randomUUID();

        MockHttpServletResponse first = postWithKey(idempotencyKey, cpfJson(VALID_CPF));
        MockHttpServletResponse retry = postWithKey(idempotencyKey, cpfJson(VALID_CPF));

        assertThat(first.getStatus()).isEqualTo(201);
        assertThat(first.getHeader("Idempotent-Replayed")).isNull();
        assertThat(retry.getStatus()).isEqualTo(201);
        assertThat(retry.getHeader("Idempotent-Replayed")).isEqualTo("true");
        assertThat(retry.getHeader("Location")).isEqualTo(first.getHeader("Location"));
        assertThat(retry.getContentAsString()).isEqualTo(first.getContentAsString());
        assertThat(pixKeys.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("RANDOM: o retry devolve o mesmo UUID gerado na primeira vez")
    void randomRetryReturnsSameGeneratedValue() throws Exception {
        UUID idempotencyKey = UUID.randomUUID();

        String first = postWithKey(idempotencyKey, "{\"keyType\":\"RANDOM\"}").getContentAsString();
        String retry = postWithKey(idempotencyKey, "{\"keyType\":\"RANDOM\"}").getContentAsString();

        assertThat((String) JsonPath.read(retry, "$.keyValue")).isEqualTo(JsonPath.read(first, "$.keyValue"));
        assertThat(pixKeys.count()).isEqualTo(1);
    }

    @Test
    @DisplayName("mesma Idempotency-Key com outro conteúdo: 422 e nada é cadastrado")
    void differentPayloadIsRejected() throws Exception {
        UUID idempotencyKey = UUID.randomUUID();
        postWithKey(idempotencyKey, cpfJson(VALID_CPF));

        mockMvc.perform(post(BASE)
                        .header("Idempotency-Key", idempotencyKey.toString())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(cpfJson(OTHER_CPF)))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "idempotency-key-reused"));

        assertThat(pixKeys.existsByKeyValue(OTHER_CPF)).isFalse();
    }

    @Test
    @DisplayName("sem Idempotency-Key, repetir o cadastro continua dando 409 de chave duplicada")
    void withoutKeyDuplicateIsConflict() throws Exception {
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(cpfJson(VALID_CPF)))
                .andExpect(status().isCreated());

        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON).content(cpfJson(VALID_CPF)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.type").value(PROBLEMS + "duplicate-pix-key"))
                .andExpect(header().doesNotExist("Idempotent-Replayed"));
        assertThat(idempotencyKeys.count()).isZero();
    }

    @Test
    @DisplayName("Idempotency-Key vencida (mais de 24 h) pode ser usada de novo para outro cadastro")
    void expiredKeyCanBeReused() throws Exception {
        UUID idempotencyKey = UUID.randomUUID();
        postWithKey(idempotencyKey, cpfJson(VALID_CPF));
        backdate(idempotencyKey, Duration.ofHours(25));

        MockHttpServletResponse response = postWithKey(idempotencyKey, cpfJson(OTHER_CPF));

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getHeader("Idempotent-Replayed")).isNull();
        assertThat(pixKeys.count()).isEqualTo(2);
        UUID newKeyId = UUID.fromString(JsonPath.read(response.getContentAsString(), "$.id"));
        assertThat(idempotencyKeys.findById(idempotencyKey)).get()
                .extracting(IdempotencyKey::getPixKeyId).isEqualTo(newKeyId);
    }

    @Test
    @DisplayName("a limpeza apaga só as Idempotency-Keys vencidas")
    void purgeDeletesOnlyExpiredKeys() throws Exception {
        UUID expired = UUID.randomUUID();
        UUID fresh = UUID.randomUUID();
        postWithKey(expired, cpfJson(VALID_CPF));
        postWithKey(fresh, cpfJson(OTHER_CPF));
        backdate(expired, Duration.ofHours(25));

        int deleted = idempotencyService.purgeExpired();

        assertThat(deleted).isEqualTo(1);

        assertThat(idempotencyKeys.existsById(expired)).isFalse();
        assertThat(idempotencyKeys.existsById(fresh)).isTrue();
        assertThat(pixKeys.count()).as("a limpeza nunca apaga chaves PIX").isEqualTo(2);
    }

    @Test
    @DisplayName("requisições simultâneas com a mesma Idempotency-Key criam uma única chave; as outras recebem "
            + "409 em processamento ou o replay")
    void concurrentRequestsCreateOnlyOneKey() throws Exception {
        UUID idempotencyKey = UUID.randomUUID();
        int threads = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                Callable<MockHttpServletResponse> call = () -> {
                    start.await();
                    return postWithKey(idempotencyKey, cpfJson(VALID_CPF));
                };
                futures.add(pool.submit(call));
            }
            start.countDown();

            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get());
            }

            assertThat(pixKeys.count()).isEqualTo(1);
            assertThat(responses).filteredOn(r -> r.getStatus() == 201 && r.getHeader("Idempotent-Replayed") == null)
                    .hasSize(1);
            assertThat(responses).allSatisfy(r -> {
                if (r.getStatus() == 409) {
                    assertThat(r.getContentAsString()).contains("idempotency-key-in-progress");
                } else {
                    assertThat(r.getStatus()).isEqualTo(201);
                }
            });
        } finally {
            pool.shutdownNow();
        }
    }

    /** Simula a passagem do tempo voltando a data de criação do registro. */
    private void backdate(UUID idempotencyKey, Duration age) {
        jdbc.update("UPDATE idempotency_keys SET created_at = ? WHERE idempotency_key = ?",
                Timestamp.from(Instant.now().minus(age)), idempotencyKey);
    }
}
