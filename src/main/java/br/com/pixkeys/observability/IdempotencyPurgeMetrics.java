package br.com.pixkeys.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Métricas da limpeza agendada das Idempotency-Keys vencidas. Nenhuma leva a chave como tag: só contagem, duração e
 * resultado da execução.
 * <ul>
 *   <li>{@code pix_keys_idempotency_purged_total}: registros vencidos apagados;</li>
 *   <li>{@code pix_keys_idempotency_purge_seconds{outcome}}: duração e número de execuções, por resultado;</li>
 *   <li>{@code pix_keys_idempotency_purge_last_success_seconds}: instante (epoch) da última execução bem-sucedida,
 *   para alertar quando a limpeza para de rodar. Zero enquanto ela não rodou.</li>
 * </ul>
 * Tudo é registrado na criação, para as séries aparecerem zeradas antes da primeira execução.
 */
@Component
public class IdempotencyPurgeMetrics {

    static final String PURGED = "pix.keys.idempotency.purged";
    static final String RUNS = "pix.keys.idempotency.purge";
    static final String LAST_SUCCESS = "pix.keys.idempotency.purge.last.success";
    static final String OUTCOME = "outcome";
    static final String SUCCESS = "success";
    static final String FAILURE = "failure";

    private final Counter purged;
    private final Timer succeeded;
    private final Timer failed;
    private final AtomicLong lastSuccessEpochSeconds = new AtomicLong();

    public IdempotencyPurgeMetrics(MeterRegistry registry) {
        this.purged = Counter.builder(PURGED)
                .description("Idempotency-Keys vencidas apagadas pela limpeza agendada")
                .register(registry);
        this.succeeded = runs(registry, SUCCESS);
        this.failed = runs(registry, FAILURE);
        Gauge.builder(LAST_SUCCESS, lastSuccessEpochSeconds, AtomicLong::get)
                .description("Instante (epoch) da última limpeza de Idempotency-Keys bem-sucedida")
                .baseUnit("seconds")
                .register(registry);
    }

    public void purgeSucceeded(int deleted, Duration elapsed, Instant finishedAt) {
        purged.increment(deleted);
        succeeded.record(elapsed);
        lastSuccessEpochSeconds.set(finishedAt.getEpochSecond());
    }

    public void purgeFailed(Duration elapsed) {
        failed.record(elapsed);
    }

    private static Timer runs(MeterRegistry registry, String outcome) {
        return Timer.builder(RUNS)
                .description("Execuções da limpeza de Idempotency-Keys vencidas")
                .tag(OUTCOME, outcome)
                .register(registry);
    }
}
