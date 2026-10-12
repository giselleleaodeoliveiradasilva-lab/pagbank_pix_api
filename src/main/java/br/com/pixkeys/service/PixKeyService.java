package br.com.pixkeys.service;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.enums.PixKeyStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.UUID;

public interface PixKeyService {

    PixKeyResponse create(CreatePixKeyRequest request);

    /** @param status filtro opcional; {@code null} retorna todas as chaves */
    Page<PixKeyResponse> findAll(PixKeyStatus status, Pageable pageable);

    PixKeyResponse findById(UUID id);

    PixKeyResponse findByKeyValue(String keyValue);

    PixKeyResponse inactivate(UUID id);
}