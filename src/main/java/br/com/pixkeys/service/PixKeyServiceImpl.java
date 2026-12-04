package br.com.pixkeys.service;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.exception.DuplicatePixKeyException;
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

import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class PixKeyServiceImpl implements PixKeyService {

    private static final Logger log = LoggerFactory.getLogger(PixKeyServiceImpl.class);

    private final PixKeyRepository repository;
    private final PixKeyMapper mapper;
    private final PixKeyMetrics metrics;

    public PixKeyServiceImpl(PixKeyRepository repository, PixKeyMapper mapper, PixKeyMetrics metrics) {
        this.repository = repository;
        this.mapper = mapper;
        this.metrics = metrics;
    }

    @Override
    @Transactional
    public PixKeyResponse create(CreatePixKeyRequest request) {
        String keyValue = resolveKeyValue(request);

        if (repository.existsByKeyValue(keyValue)) {
            throw new DuplicatePixKeyException();
        }

        PixKey saved = persist(PixKey.create(request.keyType(), keyValue));
        log.info("Pix key created: id={}, type={}", saved.getId(), saved.getKeyType());
        metrics.keyCreated(saved.getKeyType());
        return mapper.toResponse(saved);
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
        log.info("Pix key inactivated: id={}", id);
        metrics.keyInactivated(pixKey.getKeyType());
        return mapper.toResponse(pixKey);
    }

    // ===== Métodos privados =====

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