package br.com.pixkeys.mapper;

import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.entity.PixKeyAuditEvent;
import br.com.pixkeys.enums.PixKeyAuditEventType;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static br.com.pixkeys.support.PixKeyTestFactory.persistedKey;
import static org.assertj.core.api.Assertions.assertThat;

class PixKeyMapperTest {

    private final PixKeyMapper mapper = new PixKeyMapper();

    @Test
    @DisplayName("mapeia todos os campos de uma chave ativa")
    void mapsActiveKey() {
        PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);

        PixKeyResponse response = mapper.toResponse(key);

        assertThat(response.id()).isEqualTo(key.getId());
        assertThat(response.keyType()).isEqualTo(PixKeyType.CPF);
        assertThat(response.keyValue()).isEqualTo(VALID_CPF);
        assertThat(response.status()).isEqualTo(PixKeyStatus.ACTIVE);
        assertThat(response.createdAt()).isEqualTo(key.getCreatedAt());
        assertThat(response.inactivatedAt()).isNull();
    }

    @Test
    @DisplayName("mapeia todos os campos de um evento de auditoria")
    void mapsAuditEvent() {
        UUID pixKeyId = UUID.randomUUID();
        UUID correlationId = UUID.randomUUID();
        Instant occurredAt = Instant.parse("2026-12-28T10:00:00Z");
        PixKeyAuditEvent event = PixKeyAuditEvent.of(pixKeyId, PixKeyAuditEventType.INACTIVATED, "operator-42",
                correlationId, occurredAt);
        UUID eventId = UUID.randomUUID();
        ReflectionTestUtils.setField(event, "id", eventId);

        PixKeyAuditEventResponse response = mapper.toResponse(event);

        assertThat(response).isEqualTo(new PixKeyAuditEventResponse(eventId, pixKeyId,
                PixKeyAuditEventType.INACTIVATED, "operator-42", correlationId, occurredAt));
    }

    @Test
    @DisplayName("mapeia a data de inativação quando a chave está inativa")
    void mapsInactiveKey() {
        PixKey key = persistedKey(PixKeyType.EMAIL, "ana@exemplo.com");
        key.inactivate();

        PixKeyResponse response = mapper.toResponse(key);

        assertThat(response.status()).isEqualTo(PixKeyStatus.INACTIVE);
        assertThat(response.inactivatedAt()).isEqualTo(key.getInactivatedAt()).isNotNull();
    }
}