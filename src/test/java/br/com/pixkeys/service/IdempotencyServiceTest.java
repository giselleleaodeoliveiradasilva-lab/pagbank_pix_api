package br.com.pixkeys.service;

import br.com.pixkeys.entity.IdempotencyKey;
import br.com.pixkeys.exception.IdempotencyKeyInProgressException;
import br.com.pixkeys.repository.IdempotencyKeyRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class IdempotencyServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-04T10:00:00Z");
    private static final Duration TTL = Duration.ofHours(24);

    @Mock
    private IdempotencyKeyRepository repository;

    private IdempotencyService service;

    @BeforeEach
    void setUp() {
        service = new IdempotencyService(repository, Clock.fixed(NOW, ZoneOffset.UTC), TTL);
    }

    private static IdempotencyKey completed(UUID key, Instant createdAt, UUID pixKeyId) {
        IdempotencyKey record = IdempotencyKey.reserve(key, createdAt);
        record.complete(pixKeyId);
        return record;
    }

    @Test
    @DisplayName("dentro do prazo: devolve o id da chave PIX criada")
    void validKeyReturnsPixKeyId() {
        UUID key = UUID.randomUUID();
        UUID pixKeyId = UUID.randomUUID();
        IdempotencyKey record = completed(key, NOW.minus(Duration.ofHours(23)), pixKeyId);
        when(repository.findById(key)).thenReturn(Optional.of(record));

        assertThat(service.findPixKeyId(key)).contains(pixKeyId);
        verify(repository, never()).delete(any());
    }

    @Test
    @DisplayName("vencida: apaga o registro na hora e trata a chave como nova")
    void expiredKeyIsDeleted() {
        UUID key = UUID.randomUUID();
        IdempotencyKey expired = completed(key, NOW.minus(TTL), UUID.randomUUID());
        when(repository.findById(key)).thenReturn(Optional.of(expired));

        assertThat(service.findPixKeyId(key)).isEmpty();
        verify(repository).delete(expired);
        verify(repository).flush();
    }

    @Test
    @DisplayName("nunca usada: vazio")
    void unknownKeyIsEmpty() {
        UUID key = UUID.randomUUID();
        when(repository.findById(key)).thenReturn(Optional.empty());

        assertThat(service.findPixKeyId(key)).isEmpty();
    }

    @Test
    @DisplayName("reserva grava com a data do relógio")
    void reserveUsesClock() {
        UUID key = UUID.randomUUID();
        when(repository.saveAndFlush(any(IdempotencyKey.class))).thenAnswer(invocation -> invocation.getArgument(0));

        IdempotencyKey reservation = service.reserve(key);

        assertThat(reservation.getId()).isEqualTo(key);
        assertThat(reservation.getCreatedAt()).isEqualTo(NOW);
    }

    @Test
    @DisplayName("reserva barrada pela chave primária vira IdempotencyKeyInProgressException")
    void reserveConflictIsInProgress() {
        when(repository.saveAndFlush(any(IdempotencyKey.class)))
                .thenThrow(new DataIntegrityViolationException("pk_idempotency_keys"));

        assertThatThrownBy(() -> service.reserve(UUID.randomUUID()))
                .isInstanceOf(IdempotencyKeyInProgressException.class);
    }

    @Test
    @DisplayName("limpeza apaga o que foi criado até agora menos o prazo")
    void purgeUsesTtl() {
        when(repository.deleteCreatedUpTo(NOW.minus(TTL))).thenReturn(3);

        service.purgeExpired();

        verify(repository).deleteCreatedUpTo(NOW.minus(TTL));
    }
}
