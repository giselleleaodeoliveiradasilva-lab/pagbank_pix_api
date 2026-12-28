package br.com.pixkeys.service;

import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.entity.PixKeyAuditEvent;
import br.com.pixkeys.enums.PixKeyAuditEventType;
import br.com.pixkeys.mapper.PixKeyMapper;
import br.com.pixkeys.repository.PixKeyAuditEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Trilha de auditoria do ciclo de vida das chaves PIX.
 * <p>
 * A gravação exige uma transação aberta ({@link Propagation#MANDATORY}): o evento é sempre gravado junto com a
 * operação que ele descreve, e uma falha em qualquer um dos dois desfaz os dois. Chamar fora de uma transação é erro
 * de programação, e não um evento gravado sozinho.
 */
@Service
public class PixKeyAuditService {

    private final PixKeyAuditEventRepository repository;
    private final AuditContext context;
    private final PixKeyMapper mapper;

    public PixKeyAuditService(PixKeyAuditEventRepository repository, AuditContext context, PixKeyMapper mapper) {
        this.repository = repository;
        this.context = context;
        this.mapper = mapper;
    }

    /** Usa o createdAt da própria chave, para o evento e a chave contarem o mesmo instante. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordCreated(PixKey pixKey) {
        record(pixKey, PixKeyAuditEventType.CREATED, pixKey.getCreatedAt());
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordInactivated(PixKey pixKey) {
        record(pixKey, PixKeyAuditEventType.INACTIVATED, pixKey.getInactivatedAt());
    }

    /** Eventos da chave em ordem cronológica. Não confere se a chave existe: isso é do chamador. */
    @Transactional(readOnly = true)
    public List<PixKeyAuditEventResponse> findTrail(UUID pixKeyId) {
        return repository.findByPixKeyIdOrderByOccurredAtAsc(pixKeyId).stream()
                .map(mapper::toResponse)
                .toList();
    }

    private void record(PixKey pixKey, PixKeyAuditEventType type, Instant occurredAt) {
        repository.save(PixKeyAuditEvent.of(
                pixKey.getId(), type, context.actorSubject(), context.correlationId(), occurredAt));
    }
}
