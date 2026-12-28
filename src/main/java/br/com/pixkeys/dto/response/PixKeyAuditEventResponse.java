package br.com.pixkeys.dto.response;

import br.com.pixkeys.enums.PixKeyAuditEventType;

import java.time.Instant;
import java.util.UUID;

/** Evento da trilha de auditoria. Não traz o valor da chave: só o id dela. */
public record PixKeyAuditEventResponse(
        UUID id,
        UUID pixKeyId,
        PixKeyAuditEventType eventType,
        String actorSub,
        UUID correlationId,
        Instant occurredAt
) {
}
