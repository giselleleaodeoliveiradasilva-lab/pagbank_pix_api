package br.com.pixkeys.integration;

import br.com.pixkeys.observability.CorrelationIdFilter;
import br.com.pixkeys.support.AuthenticatedMockMvcConfig;
import br.com.pixkeys.service.IdempotencyPurgeJob;
import br.com.pixkeys.support.DatabaseCleanup;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Métricas no /actuator/prometheus e correlation id ponta a ponta (header, corpo do erro e log).
 * O @SpringBootTest desliga a exportação de métricas por padrão; o @AutoConfigureObservability a liga.
 */
@SpringBootTest
@AutoConfigureMockMvc
@AutoConfigureObservability
@Import(AuthenticatedMockMvcConfig.class)
@ExtendWith(OutputCaptureExtension.class)
class ObservabilityTest {

    private static final String BASE = "/api/v1/pix-keys";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private IdempotencyPurgeJob purgeJob;

    @BeforeEach
    void cleanDatabase() {
        DatabaseCleanup.deleteAll(jdbc);
    }

    /** Valor de uma série sem tags além de application, ex.: pix_keys_idempotency_purged_total{...} 3.0 */
    private static double untaggedSample(String scrape, String metric) {
        Matcher matcher = Pattern.compile("(?m)^" + metric + "\\{application=\"pix-key-api\"} (\\S+)$")
                .matcher(scrape);
        assertThat(matcher.find()).as("série %s no /actuator/prometheus", metric).isTrue();
        return Double.parseDouble(matcher.group(1));
    }

    private void createCpfKey() throws Exception {
        mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"keyType\":\"CPF\",\"keyValue\":\"" + VALID_CPF + "\"}"))
                .andExpect(status().isCreated());
    }

    /** Valor de uma série do formato texto do Prometheus, ex.: pix_keys_registrations_total{...,type="CPF"} 2.0 */
    private static double sample(String scrape, String metric, String type) {
        Matcher matcher = Pattern.compile("(?m)^" + metric + "\\{application=\"pix-key-api\",type=\"" + type
                + "\"} (\\S+)$").matcher(scrape);
        assertThat(matcher.find()).as("série %s{type=%s} no /actuator/prometheus", metric, type).isTrue();
        return Double.parseDouble(matcher.group(1));
    }

    private String scrape() throws Exception {
        return mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    @Nested
    @DisplayName("métricas (Prometheus)")
    class Metrics {

        @Test
        @DisplayName("/actuator/prometheus expõe as métricas de negócio por tipo, com a tag application")
        void exposesBusinessMetrics() throws Exception {
            // Os contadores somam entre os testes do mesmo contexto: compara antes e depois.
            String before = scrape();

            createCpfKey();
            String after = scrape();

            assertThat(sample(after, "pix_keys_registrations_total", "CPF"))
                    .isEqualTo(sample(before, "pix_keys_registrations_total", "CPF") + 1);
            assertThat(sample(after, "pix_keys_registrations_total", "EMAIL"))
                    .isEqualTo(sample(before, "pix_keys_registrations_total", "EMAIL"));
            assertThat(after).contains("pix_keys_inactivations_total{application=\"pix-key-api\",type=\"PHONE\"}");
        }

        @Test
        @DisplayName("a limpeza de Idempotency-Keys expõe contagem, execuções por resultado e o último sucesso")
        void exposesIdempotencyPurgeMetrics() throws Exception {
            String before = scrape();
            assertThat(before)
                    .contains("pix_keys_idempotency_purged_total{application=\"pix-key-api\"}")
                    .contains("pix_keys_idempotency_purge_seconds_count{application=\"pix-key-api\","
                            + "outcome=\"failure\"}")
                    .contains("pix_keys_idempotency_purge_last_success_seconds{application=\"pix-key-api\"}");

            purgeJob.run();
            String after = scrape();

            assertThat(successRuns(after)).isEqualTo(successRuns(before) + 1);
            assertThat(untaggedSample(after, "pix_keys_idempotency_purge_last_success_seconds")).isPositive();
            assertThat(untaggedSample(after, "pix_keys_idempotency_purged_total"))
                    .isGreaterThanOrEqualTo(untaggedSample(before, "pix_keys_idempotency_purged_total"));
        }

        private double successRuns(String scrape) {
            Matcher matcher = Pattern.compile("(?m)^pix_keys_idempotency_purge_seconds_count\\{application="
                    + "\"pix-key-api\",outcome=\"success\"} (\\S+)$").matcher(scrape);
            assertThat(matcher.find()).isTrue();
            return Double.parseDouble(matcher.group(1));
        }

        @Test
        @DisplayName("as métricas HTTP usam o template da rota: o valor de /by-key/ nunca aparece")
        void httpMetricsDoNotExposeKeyValue() throws Exception {
            createCpfKey();
            mockMvc.perform(get(BASE + "/by-key/" + VALID_CPF)).andExpect(status().isOk());
            mockMvc.perform(get(BASE + "/by-key/ana@exemplo.com")).andExpect(status().isNotFound());

            assertThat(scrape())
                    .contains("uri=\"/api/v1/pix-keys/by-key/{keyValue}\"")
                    .doesNotContain(VALID_CPF)
                    .doesNotContain("ana@exemplo.com");
        }
    }

    @Nested
    @DisplayName("correlation id")
    class CorrelationId {

        @Test
        @DisplayName("é devolvido no header da resposta e aparece nas linhas de log da requisição")
        void isReturnedAndLogged(CapturedOutput output) throws Exception {
            String correlationId = mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"keyType\":\"RANDOM\"}"))
                    .andExpect(status().isCreated())
                    .andExpect(header().exists(CorrelationIdFilter.HEADER))
                    .andReturn().getResponse().getHeader(CorrelationIdFilter.HEADER);

            assertThat(output.getAll()).containsPattern(
                    "\\[" + correlationId + "\\] .*Pix key created");
        }

        @Test
        @DisplayName("o id enviado pelo cliente é propagado e volta no corpo do erro (Problem Details)")
        void clientIdIsPropagatedToProblemDetails() throws Exception {
            String correlationId = UUID.randomUUID().toString();

            mockMvc.perform(get(BASE + "/{id}", UUID.randomUUID()).header(CorrelationIdFilter.HEADER, correlationId))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string(CorrelationIdFilter.HEADER, correlationId))
                    .andExpect(jsonPath("$.correlationId").value(correlationId));
        }

        @Test
        @DisplayName("um CPF no header não é aceito como correlation id: nem no log, nem na resposta")
        void personalDataInHeaderIsDiscarded(CapturedOutput output) throws Exception {
            mockMvc.perform(get(BASE + "/{id}", UUID.randomUUID()).header(CorrelationIdFilter.HEADER, VALID_CPF))
                    .andExpect(status().isNotFound())
                    .andExpect(header().string(CorrelationIdFilter.HEADER, org.hamcrest.Matchers.not(VALID_CPF)))
                    .andExpect(jsonPath("$.correlationId", org.hamcrest.Matchers.not(containsString(VALID_CPF))));

            assertThat(output.getAll()).doesNotContain(VALID_CPF);
        }
    }
}
