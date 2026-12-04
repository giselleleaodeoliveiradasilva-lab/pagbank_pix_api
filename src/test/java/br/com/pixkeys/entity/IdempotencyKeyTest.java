package br.com.pixkeys.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IdempotencyKeyTest {

    private static final Instant CREATED_AT = Instant.parse("2026-12-04T10:00:00Z");
    private static final Duration TTL = Duration.ofHours(24);

    @Test
    @DisplayName("nasce reservada e nova (INSERT, nunca merge), sem chave PIX")
    void reservationIsNewAndIncomplete() {
        IdempotencyKey key = IdempotencyKey.reserve(UUID.randomUUID(), CREATED_AT);

        assertThat(key.isNew()).isTrue();
        assertThat(key.getPixKeyId()).isNull();
    }

    @Test
    @DisplayName("complete liga a chave PIX uma única vez")
    void completesOnlyOnce() {
        IdempotencyKey key = IdempotencyKey.reserve(UUID.randomUUID(), CREATED_AT);
        UUID pixKeyId = UUID.randomUUID();

        key.complete(pixKeyId);

        assertThat(key.getPixKeyId()).isEqualTo(pixKeyId);
        assertThatThrownBy(() -> key.complete(UUID.randomUUID())).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("vale até um instante antes do prazo e vence no instante exato")
    void expiresAtTheBoundary() {
        IdempotencyKey key = IdempotencyKey.reserve(UUID.randomUUID(), CREATED_AT);
        Instant deadline = CREATED_AT.plus(TTL);

        assertThat(key.isExpired(deadline.minusNanos(1), TTL)).isFalse();
        assertThat(key.isExpired(deadline, TTL)).isTrue();
    }

    @Test
    @DisplayName("toString não traz dado pessoal e equals usa só a Idempotency-Key")
    void equalityAndToString() {
        UUID id = UUID.randomUUID();
        IdempotencyKey a = IdempotencyKey.reserve(id, CREATED_AT);
        IdempotencyKey b = IdempotencyKey.reserve(id, CREATED_AT.plusSeconds(1));

        assertThat(a).isEqualTo(b).hasSameHashCodeAs(b);
        assertThat(a).isNotEqualTo(IdempotencyKey.reserve(UUID.randomUUID(), CREATED_AT));
        assertThat(a.toString()).contains(id.toString());
    }
}
