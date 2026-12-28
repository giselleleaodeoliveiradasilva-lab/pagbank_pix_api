package br.com.pixkeys.repository;

import br.com.pixkeys.entity.PixKeyAuditEvent;
import org.springframework.data.repository.Repository;

import java.util.List;
import java.util.UUID;

/**
 * Estende {@link Repository}, e não JpaRepository, de propósito: a trilha é append-only, então só existem gravar e
 * ler. Nenhum método de update ou delete fica disponível para a aplicação.
 */
public interface PixKeyAuditEventRepository extends Repository<PixKeyAuditEvent, UUID> {

    PixKeyAuditEvent save(PixKeyAuditEvent event);

    List<PixKeyAuditEvent> findByPixKeyIdOrderByOccurredAtAsc(UUID pixKeyId);
}
