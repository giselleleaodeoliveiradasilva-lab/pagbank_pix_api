package br.com.pixkeys.service;

import br.com.pixkeys.entity.IdempotencyKey;
import br.com.pixkeys.exception.IdempotencyKeyInProgressException;
import br.com.pixkeys.repository.IdempotencyKeyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Guarda e consulta as Idempotency-Keys do cadastro. Roda dentro da transação do cadastro, de modo que a chave
 * PIX e o registro de idempotência são gravados juntos ou não são gravados.
 */
@Service
@Transactional
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    private final IdempotencyKeyRepository repository;
    private final Clock clock;
    private final Duration ttl;

    public IdempotencyService(IdempotencyKeyRepository repository,
                              Clock clock,
                              @Value("${pixkeys.idempotency.ttl:PT24H}") Duration ttl) {
        this.repository = repository;
        this.clock = clock;
        this.ttl = ttl;
    }

    /**
     * Id da chave PIX criada com esta Idempotency-Key, se ela foi usada dentro do prazo. Um registro vencido é
     * apagado na hora, para a chave poder ser usada de novo.
     */
    public Optional<UUID> findPixKeyId(UUID idempotencyKey) {
        Optional<IdempotencyKey> found = repository.findById(idempotencyKey);
        if (found.isPresent() && found.get().isExpired(clock.instant(), ttl)) {
            repository.delete(found.get());
            // Tira o registro apagado do contexto de persistência antes de um novo com o mesmo id ser gravado.
            repository.flush();
            return Optional.empty();
        }
        return found.map(IdempotencyKey::getPixKeyId);
    }

    /**
     * Reserva a Idempotency-Key antes de a chave PIX ser gravada. O INSERT vai na hora para o banco: se outra
     * requisição com a mesma chave está no meio do cadastro, esta espera na chave primária e, quando a outra
     * termina, é recusada como em processamento. O cliente repete e recebe o replay.
     * <p>
     * A reserva devolvida está gerenciada pelo JPA: {@link IdempotencyKey#complete} vira UPDATE no commit.
     */
    public IdempotencyKey reserve(UUID idempotencyKey) {
        try {
            return repository.saveAndFlush(IdempotencyKey.reserve(idempotencyKey, clock.instant()));
        } catch (DataIntegrityViolationException ex) {
            throw new IdempotencyKeyInProgressException();
        }
    }

    @Scheduled(fixedDelayString = "${pixkeys.idempotency.purge-interval:PT1H}",
            initialDelayString = "${pixkeys.idempotency.purge-interval:PT1H}")
    public void purgeExpired() {
        int deleted = repository.deleteCreatedUpTo(clock.instant().minus(ttl));
        if (deleted > 0) {
            log.info("Expired idempotency keys purged: count={}", deleted);
        }
    }
}
