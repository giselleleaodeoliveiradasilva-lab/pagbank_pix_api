package br.com.pixkeys.repository;

import br.com.pixkeys.entity.IdempotencyKey;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKey, UUID> {

    /** Delete em lote, direto no banco: não carrega os registros vencidos para a memória. */
    @Modifying
    @Query("delete from IdempotencyKey i where i.createdAt <= :limit")
    int deleteCreatedUpTo(@Param("limit") Instant limit);
}
