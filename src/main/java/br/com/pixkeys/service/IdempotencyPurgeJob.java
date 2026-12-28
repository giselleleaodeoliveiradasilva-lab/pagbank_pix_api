package br.com.pixkeys.service;

import br.com.pixkeys.observability.IdempotencyPurgeMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;

/**
 * Agenda a limpeza das Idempotency-Keys vencidas e registra cada execução em métricas e em log.
 * <p>
 * Fica fora da transação do {@link IdempotencyService#purgeExpired()} de propósito: assim a duração inclui o commit,
 * e uma falha no commit também é contada como falha, em vez de escapar depois de o job já ter registrado sucesso.
 * <p>
 * O log leva só contagem, duração e resultado: nenhum id de Idempotency-Key e nenhum dado de chave PIX. Os mesmos
 * valores vão como pares chave-valor (SLF4J), que viram campos próprios no log JSON (ECS) do prod.
 */
@Component
public class IdempotencyPurgeJob {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyPurgeJob.class);

    private final IdempotencyService idempotency;
    private final IdempotencyPurgeMetrics metrics;
    private final Clock clock;

    public IdempotencyPurgeJob(IdempotencyService idempotency, IdempotencyPurgeMetrics metrics, Clock clock) {
        this.idempotency = idempotency;
        this.metrics = metrics;
        this.clock = clock;
    }

    /**
     * Uma falha é registrada e engolida: a próxima execução tenta de novo. Repassá-la ao agendador só repetiria o
     * stack trace no log.
     */
    @Scheduled(fixedDelayString = "${pixkeys.idempotency.purge-interval:PT1H}",
            initialDelayString = "${pixkeys.idempotency.purge-interval:PT1H}")
    public void run() {
        long start = System.nanoTime();
        try {
            int deleted = idempotency.purgeExpired();
            Duration elapsed = elapsedSince(start);
            metrics.purgeSucceeded(deleted, elapsed, clock.instant());
            log.atInfo()
                    .setMessage("Idempotency keys purge finished: outcome=success, deleted={}, durationMs={}")
                    .addArgument(deleted)
                    .addArgument(elapsed.toMillis())
                    .addKeyValue("purge.outcome", "success")
                    .addKeyValue("purge.deleted", deleted)
                    .addKeyValue("purge.duration_ms", elapsed.toMillis())
                    .log();
        } catch (RuntimeException ex) {
            Duration elapsed = elapsedSince(start);
            metrics.purgeFailed(elapsed);
            log.atError()
                    .setMessage("Idempotency keys purge failed: outcome=failure, durationMs={}")
                    .addArgument(elapsed.toMillis())
                    .addKeyValue("purge.outcome", "failure")
                    .addKeyValue("purge.duration_ms", elapsed.toMillis())
                    .setCause(ex)
                    .log();
        }
    }

    private static Duration elapsedSince(long startNanos) {
        return Duration.ofNanos(System.nanoTime() - startNanos);
    }
}
