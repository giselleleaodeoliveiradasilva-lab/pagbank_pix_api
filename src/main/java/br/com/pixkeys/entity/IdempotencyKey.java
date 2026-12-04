package br.com.pixkeys.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.data.domain.Persistable;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Registro de uma Idempotency-Key: liga a chave enviada pelo cliente à chave PIX que ela criou.
 * <p>
 * Nasce reservada (sem chave PIX) e é completada na mesma transação do cadastro, logo depois de a chave PIX ser
 * gravada. Fora dessa transação, todo registro visível está completo.
 * <p>
 * Implementa {@link Persistable} porque o id vem do cliente: sem isso, o Spring Data trataria toda instância
 * como existente e faria merge (SELECT + UPDATE), e duas requisições simultâneas com a mesma chave poderiam
 * sobrescrever uma à outra em vez de bater na chave primária.
 */
@Entity
@Table(name = "idempotency_keys")
public class IdempotencyKey implements Persistable<UUID> {

    @Id
    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID key;

    @Column(name = "pix_key_id")
    private UUID pixKeyId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Transient
    private boolean isNew = true;

    /** Exigido pelo JPA. Não use diretamente. */
    protected IdempotencyKey() {
    }

    private IdempotencyKey(UUID key, Instant createdAt) {
        this.key = Objects.requireNonNull(key, "key must not be null");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static IdempotencyKey reserve(UUID key, Instant createdAt) {
        return new IdempotencyKey(key, createdAt);
    }

    /** Liga a reserva à chave PIX criada. Só pode acontecer uma vez. */
    public void complete(UUID pixKeyId) {
        Objects.requireNonNull(pixKeyId, "pixKeyId must not be null");
        if (this.pixKeyId != null) {
            throw new IllegalStateException("Idempotency key already completed");
        }
        this.pixKeyId = pixKeyId;
    }

    /** Vencida quando já passou o prazo inteiro: no instante exato do vencimento, já não vale. */
    public boolean isExpired(Instant now, Duration ttl) {
        return !createdAt.plus(ttl).isAfter(now);
    }

    @PostLoad
    @PostPersist
    void markNotNew() {
        this.isNew = false;
    }

    @Override
    public UUID getId() {
        return key;
    }

    @Override
    public boolean isNew() {
        return isNew;
    }

    public UUID getPixKeyId() {
        return pixKeyId;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof IdempotencyKey other)) return false;
        return key != null && key.equals(other.key);
    }

    @Override
    public int hashCode() {
        return IdempotencyKey.class.hashCode();
    }

    @Override
    public String toString() {
        return "IdempotencyKey{key=" + key + ", pixKeyId=" + pixKeyId + ", createdAt=" + createdAt + "}";
    }
}
