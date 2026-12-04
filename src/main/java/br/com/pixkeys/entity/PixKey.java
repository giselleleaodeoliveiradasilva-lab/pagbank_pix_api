package br.com.pixkeys.entity;

import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import jakarta.persistence.Version;

@Entity
@Table(
        name = "pix_keys",
        uniqueConstraints = @UniqueConstraint(name = "uk_pix_keys_key_value", columnNames = "key_value"),
        indexes = @Index(name = "idx_pix_keys_status", columnList = "status")
)
public class PixKey {

    /** Limite do e-mail como chave PIX (77 caracteres). */
    private static final int KEY_VALUE_MAX_LENGTH = 77;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Controle de concorrência otimista: impede inativações simultâneas silenciosas. */
    @Version
    private Long version;

    @Enumerated(EnumType.STRING)
    @Column(name = "key_type", nullable = false, updatable = false, length = 10)
    private PixKeyType keyType;

    @Column(name = "key_value", nullable = false, updatable = false, length = KEY_VALUE_MAX_LENGTH)
    private String keyValue;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private PixKeyStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "inactivated_at")
    private Instant inactivatedAt;

    /** Exigido pelo JPA. Não use diretamente. */
    protected PixKey() {
    }

    private PixKey(PixKeyType keyType, String keyValue) {
        this.keyType = Objects.requireNonNull(keyType, "keyType must not be null");
        this.keyValue = Objects.requireNonNull(keyValue, "keyValue must not be null");
        this.status = PixKeyStatus.ACTIVE;
    }

    /** Factory method: toda chave nasce ativa. */
    public static PixKey create(PixKeyType keyType, String keyValue) {
        return new PixKey(keyType, keyValue);
    }

    @PrePersist
    void onCreate() {
        this.createdAt = now();
    }

    // ===== Comportamento de domínio =====

    public boolean isActive() {
        return status == PixKeyStatus.ACTIVE;
    }

    /**
     * Inativa a chave. A regra de negócio "já inativa" é tratada na camada de Service;
     * aqui fica apenas a proteção da invariante.
     */
    public void inactivate() {
        if (!isActive()) {
            throw new IllegalStateException("Pix key is already inactive");
        }
        this.status = PixKeyStatus.INACTIVE;
        this.inactivatedAt = now();
    }

    // ===== Getters (sem setters: estado só muda via comportamento) =====

    public UUID getId() {
        return id;
    }

    public PixKeyType getKeyType() {
        return keyType;
    }

    public String getKeyValue() {
        return keyValue;
    }

    public PixKeyStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getInactivatedAt() {
        return inactivatedAt;
    }

    // ===== equals/hashCode baseados no id (seguro com proxies do Hibernate) =====

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PixKey other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return PixKey.class.hashCode();
    }

    @Override
    public String toString() {
        return "PixKey{id=" + id + ", keyType=" + keyType + ", status=" + status + "}";
    }

    /**
     * Truncado em microssegundos, a precisão da coluna TIMESTAMP(6): sem isso, a resposta do cadastro (com os
     * nanossegundos do relógio) divergiria de toda leitura posterior da mesma chave.
     */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MICROS);
    }}
