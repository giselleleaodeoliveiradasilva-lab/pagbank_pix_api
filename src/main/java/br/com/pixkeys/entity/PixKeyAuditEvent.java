package br.com.pixkeys.entity;

import br.com.pixkeys.enums.PixKeyAuditEventType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Evento da trilha de auditoria de uma chave PIX. Append-only: nasce completo e nunca muda ({@link Immutable} faz o
 * Hibernate ignorar qualquer alteração).
 * <p>
 * Não carrega o valor da chave: a ligação com a chave é só pelo id. O {@code actorSub} identifica quem agiu e por
 * isso também fica fora do {@link #toString()}.
 */
@Entity
@Immutable
@Table(name = "pix_key_audit_events")
public class PixKeyAuditEvent {

    static final int ACTOR_SUB_MAX_LENGTH = 255;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "pix_key_id", nullable = false, updatable = false)
    private UUID pixKeyId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, updatable = false, length = 20)
    private PixKeyAuditEventType eventType;

    @Column(name = "actor_sub", nullable = false, updatable = false, length = ACTOR_SUB_MAX_LENGTH)
    private String actorSub;

    @Column(name = "correlation_id", updatable = false)
    private UUID correlationId;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    /** Exigido pelo JPA. Não use diretamente. */
    protected PixKeyAuditEvent() {
    }

    private PixKeyAuditEvent(UUID pixKeyId, PixKeyAuditEventType eventType, String actorSub, UUID correlationId,
                             Instant occurredAt) {
        this.pixKeyId = Objects.requireNonNull(pixKeyId, "pixKeyId must not be null");
        this.eventType = Objects.requireNonNull(eventType, "eventType must not be null");
        this.actorSub = Objects.requireNonNull(actorSub, "actorSub must not be null");
        this.correlationId = correlationId;
        this.occurredAt = Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }

    /** @param correlationId opcional: nulo quando o evento não nasce de uma requisição HTTP */
    public static PixKeyAuditEvent of(UUID pixKeyId, PixKeyAuditEventType eventType, String actorSub,
                                      UUID correlationId, Instant occurredAt) {
        return new PixKeyAuditEvent(pixKeyId, eventType, actorSub, correlationId, occurredAt);
    }

    public UUID getId() {
        return id;
    }

    public UUID getPixKeyId() {
        return pixKeyId;
    }

    public PixKeyAuditEventType getEventType() {
        return eventType;
    }

    public String getActorSub() {
        return actorSub;
    }

    public UUID getCorrelationId() {
        return correlationId;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PixKeyAuditEvent other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return PixKeyAuditEvent.class.hashCode();
    }

    @Override
    public String toString() {
        return "PixKeyAuditEvent{id=" + id + ", pixKeyId=" + pixKeyId + ", eventType=" + eventType + "}";
    }
}
