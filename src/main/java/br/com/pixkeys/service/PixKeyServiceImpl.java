package br.com.pixkeys.service;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.entity.IdempotencyKey;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.exception.DuplicatePixKeyException;
import br.com.pixkeys.exception.IdempotencyKeyReusedException;
import br.com.pixkeys.exception.PixKeyAlreadyInactiveException;
import br.com.pixkeys.exception.PixKeyNotFoundException;
import br.com.pixkeys.mapper.PixKeyMapper;
import br.com.pixkeys.observability.PixKeyMetrics;
import br.com.pixkeys.repository.PixKeyRepository;
import br.com.pixkeys.validation.KeyNormalizer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class PixKeyServiceImpl implements PixKeyService {

    private static final Logger log = LoggerFactory.getLogger(PixKeyServiceImpl.class);

    private final PixKeyRepository repository;
    private final PixKeyMapper mapper;
    private final PixKeyMetrics metrics;
    private final IdempotencyService idempotency;
    private final PixKeyAuditService audit;

    public PixKeyServiceImpl(PixKeyRepository repository,
                             PixKeyMapper mapper,
                             PixKeyMetrics metrics,
                             IdempotencyService idempotency,
                             PixKeyAuditService audit) {
        this.repository = repository;
        this.mapper = mapper;
        this.metrics = metrics;
        this.idempotency = idempotency;
        this.audit = audit;
    }

    @Override
    @Transactional
    public CreatePixKeyResult create(CreatePixKeyRequest request, UUID idempotencyKey) {
        if (idempotencyKey != null) {
            Optional<UUID> previous = idempotency.findPixKeyId(idempotencyKey);
            if (previous.isPresent()) {
                return replay(request, previous.get());
            }
        }

        // A reserva vem antes da checagem de duplicidade: se outra requisição com a mesma Idempotency-Key gravar a
        // chave entre a consulta acima e a checagem, esta tem de ser recusada como em processamento, e não como
        // chave duplicada. Numa duplicidade real, a exceção desfaz a transação e a reserva junto.
        IdempotencyKey reservation = (idempotencyKey != null) ? idempotency.reserve(idempotencyKey) : null;

        String keyValue = resolveKeyValue(request);

        if (repository.existsByKeyValue(keyValue)) {
            throw new DuplicatePixKeyException();
        }

        PixKey saved = persist(PixKey.create(request.keyType(), keyValue));
        // Mesma transação: se o evento não for gravado, a chave também não é.
        audit.recordCreated(saved);
        if (reservation != null) {
            reservation.complete(saved.getId());
        }
        log.info("Pix key created: id={}, type={}", saved.getId(), saved.getKeyType());
        metrics.keyCreated(saved.getKeyType());
        return new CreatePixKeyResult(mapper.toResponse(saved), false);
    }

    @Override
    public Page<PixKeyResponse> findAll(PixKeyStatus status, Pageable pageable) {
        Page<PixKey> page = (status == null)
                ? repository.findAll(pageable)
                : repository.findByStatus(status, pageable);
        return page.map(mapper::toResponse);
    }

    @Override
    public PixKeyResponse findById(UUID id) {
        return mapper.toResponse(getByIdOrThrow(id));
    }

    @Override
    public PixKeyResponse findByKeyValue(String keyValue) {
        return repository.findByKeyValue(KeyNormalizer.normalize(keyValue))
                .map(mapper::toResponse)
                .orElseThrow(PixKeyNotFoundException::byKeyValue);
    }

    @Override
    @Transactional
    public PixKeyResponse inactivate(UUID id) {
        PixKey pixKey = getByIdOrThrow(id);

        if (!pixKey.isActive()) {
            throw new PixKeyAlreadyInactiveException(id);
        }

        pixKey.inactivate();
        audit.recordInactivated(pixKey);
        log.info("Pix key inactivated: id={}", id);
        metrics.keyInactivated(pixKey.getKeyType());
        return mapper.toResponse(pixKey);
    }

    @Override
    public List<PixKeyAuditEventResponse> findAuditTrail(UUID id) {
        if (!repository.existsById(id)) {
            throw PixKeyNotFoundException.byId(id);
        }
        return audit.findTrail(id);
    }

    // ===== Métodos privados =====

    /**
     * A Idempotency-Key já criou uma chave: devolve essa chave se o pedido for o mesmo. O pedido é comparado com a
     * própria chave PIX (tipo e valor normalizado), e não com uma cópia do corpo original, que traria dado pessoal.
     */
    private CreatePixKeyResult replay(CreatePixKeyRequest request, UUID pixKeyId) {
        PixKey existing = getByIdOrThrow(pixKeyId);
        if (!isSameRequest(request, existing)) {
            throw new IdempotencyKeyReusedException();
        }
        log.info("Pix key creation replayed: id={}, type={}", existing.getId(), existing.getKeyType());
        metrics.creationReplayed();
        return new CreatePixKeyResult(mapper.toResponse(existing), true);
    }

    /** RANDOM não tem valor no pedido: basta o tipo. Nos demais, o valor normalizado também precisa bater. */
    private static boolean isSameRequest(CreatePixKeyRequest request, PixKey existing) {
        if (request.keyType() != existing.getKeyType()) {
            return false;
        }
        return !request.keyType().isValueProvidedByClient()
                || KeyNormalizer.normalize(request.keyValue()).equals(existing.getKeyValue());
    }

    private PixKey getByIdOrThrow(UUID id) {
        return repository.findById(id)
                .orElseThrow(() -> PixKeyNotFoundException.byId(id));
    }

    /** RANDOM: o servidor gera o UUID. Demais tipos: valor do cliente, normalizado. */
    private String resolveKeyValue(CreatePixKeyRequest request) {
        return request.keyType().isValueProvidedByClient()
                ? KeyNormalizer.normalize(request.keyValue())
                : UUID.randomUUID().toString();
    }

    /**
     * saveAndFlush força o INSERT dentro do try. Se duas requisições simultâneas passarem
     * pelo existsByKeyValue, a constraint única do banco barra a segunda.
     */
    private PixKey persist(PixKey pixKey) {
        try {
            return repository.saveAndFlush(pixKey);
        } catch (DataIntegrityViolationException ex) {
            throw new DuplicatePixKeyException();
        }
    }
}