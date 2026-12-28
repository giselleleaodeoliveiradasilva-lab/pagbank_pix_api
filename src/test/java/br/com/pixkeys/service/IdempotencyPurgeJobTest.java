package br.com.pixkeys.service;

import br.com.pixkeys.observability.IdempotencyPurgeMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class IdempotencyPurgeJobTest {

    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");

    @Mock
    private IdempotencyService idempotency;

    private SimpleMeterRegistry registry;
    private IdempotencyPurgeJob job;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        job = new IdempotencyPurgeJob(idempotency, new IdempotencyPurgeMetrics(registry), Clock.fixed(NOW,
                ZoneOffset.UTC));
    }

    private long runs(String outcome) {
        return registry.get("pix.keys.idempotency.purge").tag("outcome", outcome).timer().count();
    }

    private double purged() {
        return registry.get("pix.keys.idempotency.purged").counter().count();
    }

    private double lastSuccess() {
        return registry.get("pix.keys.idempotency.purge.last.success").gauge().value();
    }

    @Test
    @DisplayName("antes da primeira execução, todas as séries existem zeradas")
    void metersStartAtZero() {
        assertThat(purged()).isZero();
        assertThat(runs("success")).isZero();
        assertThat(runs("failure")).isZero();
        assertThat(lastSuccess()).isZero();
    }

    @Test
    @DisplayName("sucesso: soma os apagados, conta a execução, marca o último sucesso e loga sem dado sensível")
    void successRecordsMetricsAndLog(CapturedOutput output) {
        when(idempotency.purgeExpired()).thenReturn(3, 2);

        job.run();
        job.run();

        assertThat(purged()).isEqualTo(5.0);
        assertThat(runs("success")).isEqualTo(2);
        assertThat(runs("failure")).isZero();
        assertThat(lastSuccess()).isEqualTo(NOW.getEpochSecond());
        assertThat(output.getAll())
                .contains("Idempotency keys purge finished: outcome=success, deleted=3, durationMs=")
                .contains("deleted=2");
    }

    @Test
    @DisplayName("nada vencido: ainda conta a execução e loga deleted=0, para provar que a rotina rodou")
    void emptyRunIsStillRecorded(CapturedOutput output) {
        when(idempotency.purgeExpired()).thenReturn(0);

        job.run();

        assertThat(runs("success")).isEqualTo(1);
        assertThat(purged()).isZero();
        assertThat(output.getAll()).contains("outcome=success, deleted=0");
    }

    @Test
    @DisplayName("falha: conta como failure, não soma apagados nem mexe no último sucesso, e não derruba o agendador")
    void failureIsRecordedAndSwallowed(CapturedOutput output) {
        when(idempotency.purgeExpired()).thenThrow(new DataAccessResourceFailureException("db down"));

        assertThatCode(job::run).doesNotThrowAnyException();

        assertThat(runs("failure")).isEqualTo(1);
        assertThat(runs("success")).isZero();
        assertThat(purged()).isZero();
        assertThat(lastSuccess()).isZero();
        assertThat(output.getAll()).contains("Idempotency keys purge failed: outcome=failure");
    }
}
