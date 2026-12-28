package br.com.pixkeys.service;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.enums.PixKeyStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface PixKeyService {

    /**
     * @param idempotencyKey opcional; se a mesma chave já criou esta chave PIX, nada é criado e o resultado
     *                       vem com {@code replayed = true}
     */
    CreatePixKeyResult create(CreatePixKeyRequest request, UUID idempotencyKey);

    /** @param status filtro opcional; {@code null} retorna todas as chaves */
    Page<PixKeyResponse> findAll(PixKeyStatus status, Pageable pageable);

    PixKeyResponse findById(UUID id);

    PixKeyResponse findByKeyValue(String keyValue);

    PixKeyResponse inactivate(UUID id);

    /** Eventos de auditoria da chave, em ordem cronológica. */
    List<PixKeyAuditEventResponse> findAuditTrail(UUID id);
}
