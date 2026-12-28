package br.com.pixkeys.entity;

import br.com.pixkeys.enums.PixKeyAuditEventType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class PixKeyAuditEventTest {

    private static final UUID PIX_KEY_ID = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-28T10:00:00Z");

    @Test
    @DisplayName("nasce com todos os campos; correlation id é opcional")
    void createsEvent() {
        PixKeyAuditEvent event = PixKeyAuditEvent.of(PIX_KEY_ID, PixKeyAuditEventType.CREATED, "user", null, NOW);

        assertThat(event.getPixKeyId()).isEqualTo(PIX_KEY_ID);
        assertThat(event.getEventType()).isEqualTo(PixKeyAuditEventType.CREATED);
        assertThat(event.getActorSub()).isEqualTo("user");
        assertThat(event.getCorrelationId()).isNull();
        assertThat(event.getOccurredAt()).isEqualTo(NOW);
        assertThat(event.getId()).isNull();
    }

    @Test
    @DisplayName("chave, tipo, autor e instante são obrigatórios")
    void requiresMandatoryFields() {
        assertThatNullPointerException()
                .isThrownBy(() -> PixKeyAuditEvent.of(null, PixKeyAuditEventType.CREATED, "user", null, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> PixKeyAuditEvent.of(PIX_KEY_ID, null, "user", null, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> PixKeyAuditEvent.of(PIX_KEY_ID, PixKeyAuditEventType.CREATED, null, null, NOW));
        assertThatNullPointerException()
                .isThrownBy(() -> PixKeyAuditEvent.of(PIX_KEY_ID, PixKeyAuditEventType.CREATED, "user", null, null));
    }

    @Test
    @DisplayName("toString não traz o autor")
    void toStringOmitsActor() {
        PixKeyAuditEvent event = PixKeyAuditEvent.of(PIX_KEY_ID, PixKeyAuditEventType.INACTIVATED,
                "operator-42", UUID.randomUUID(), NOW);

        assertThat(event.toString()).contains(PIX_KEY_ID.toString(), "INACTIVATED").doesNotContain("operator-42");
    }

    @Test
    @DisplayName("equals e hashCode pelo id: sem id, só é igual a si mesmo")
    void equalityById() {
        PixKeyAuditEvent a = PixKeyAuditEvent.of(PIX_KEY_ID, PixKeyAuditEventType.CREATED, "user", null, NOW);
        PixKeyAuditEvent b = PixKeyAuditEvent.of(PIX_KEY_ID, PixKeyAuditEventType.CREATED, "user", null, NOW);
        assertThat(a).isEqualTo(a).isNotEqualTo(b).isNotEqualTo("outro tipo");

        UUID id = UUID.randomUUID();
        ReflectionTestUtils.setField(a, "id", id);
        ReflectionTestUtils.setField(b, "id", id);
        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
    }
}
