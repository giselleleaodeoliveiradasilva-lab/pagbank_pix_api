package br.com.pixkeys.dto.response;

import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;

import java.time.Instant;
import java.util.UUID;

public record PixKeyResponse(
        UUID id,
        PixKeyType keyType,
        String keyValue,
        PixKeyStatus status,
        Instant createdAt,
        Instant inactivatedAt
) {
}
