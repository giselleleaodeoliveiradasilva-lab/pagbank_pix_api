package br.com.pixkeys.repository;

import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.entity.PixKeyAuditEvent;
import br.com.pixkeys.enums.PixKeyAuditEventType;
import br.com.pixkeys.enums.PixKeyType;
import br.com.pixkeys.support.PostgresContainerConfig;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Schema da V3 contra o PostgreSQL: FK, unicidade por tipo de evento e imutabilidade. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(PostgresContainerConfig.class)
@ActiveProfiles("test")
class PixKeyAuditEventRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-12-28T10:00:00Z");

    @Autowired
    private PixKeyAuditEventRepository repository;

    @Autowired
    private PixKeyRepository pixKeys;

    @Autowired
    private TestEntityManager em;

    private PixKey persistedKey() {
        return pixKeys.saveAndFlush(PixKey.create(PixKeyType.CPF, VALID_CPF));
    }

    private static PixKeyAuditEvent event(UUID pixKeyId, PixKeyAuditEventType type, Instant at) {
        return PixKeyAuditEvent.of(pixKeyId, type, "operator-42", UUID.randomUUID(), at);
    }

    @Test
    @DisplayName("grava e devolve os eventos da chave em ordem cronológica, sem misturar outras chaves")
    void savesAndFindsInChronologicalOrder() {
        PixKey key = persistedKey();
        PixKey other = pixKeys.saveAndFlush(PixKey.create(PixKeyType.RANDOM, UUID.randomUUID().toString()));
        repository.save(event(key.getId(), PixKeyAuditEventType.INACTIVATED, T0.plus(1, ChronoUnit.HOURS)));
        repository.save(event(key.getId(), PixKeyAuditEventType.CREATED, T0));
        repository.save(event(other.getId(), PixKeyAuditEventType.CREATED, T0));
        em.flush();
        em.clear();

        List<PixKeyAuditEvent> trail = repository.findByPixKeyIdOrderByOccurredAtAsc(key.getId());

        assertThat(trail).extracting(PixKeyAuditEvent::getEventType)
                .containsExactly(PixKeyAuditEventType.CREATED, PixKeyAuditEventType.INACTIVATED);
        assertThat(trail.get(0).getId()).isNotNull();
        assertThat(trail.get(0).getActorSub()).isEqualTo("operator-42");
        assertThat(trail.get(0).getOccurredAt()).isEqualTo(T0);
    }

    @Test
    @DisplayName("FK: não existe evento de uma chave que não existe")
    void rejectsEventForUnknownKey() {
        repository.save(event(UUID.randomUUID(), PixKeyAuditEventType.CREATED, T0));

        assertThatThrownBy(() -> em.flush()).isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("no máximo um evento de cada tipo por chave")
    void rejectsSecondEventOfSameType() {
        PixKey key = persistedKey();
        repository.save(event(key.getId(), PixKeyAuditEventType.CREATED, T0));
        em.flush();

        repository.save(event(key.getId(), PixKeyAuditEventType.CREATED, T0.plusSeconds(1)));

        assertThatThrownBy(() -> em.flush()).isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("FK sem cascata: uma chave com histórico não pode ser apagada")
    void keyWithHistoryCannotBeDeleted() {
        PixKey key = persistedKey();
        repository.save(event(key.getId(), PixKeyAuditEventType.CREATED, T0));
        em.flush();

        em.remove(key);

        assertThatThrownBy(() -> em.flush()).isInstanceOf(PersistenceException.class);
    }

    @Test
    @DisplayName("@Immutable: uma alteração no evento carregado nunca chega ao banco")
    void eventIsImmutable() {
        PixKey key = persistedKey();
        UUID id = repository.save(event(key.getId(), PixKeyAuditEventType.CREATED, T0)).getId();
        em.flush();
        em.clear();

        PixKeyAuditEvent loaded = repository.findByPixKeyIdOrderByOccurredAtAsc(key.getId()).get(0);
        ReflectionTestUtils.setField(loaded, "actorSub", "someone-else");
        ReflectionTestUtils.setField(loaded, "eventType", PixKeyAuditEventType.INACTIVATED);
        em.flush();
        em.clear();

        PixKeyAuditEvent reloaded = repository.findByPixKeyIdOrderByOccurredAtAsc(key.getId()).get(0);
        assertThat(reloaded.getId()).isEqualTo(id);
        assertThat(reloaded.getActorSub()).isEqualTo("operator-42");
        assertThat(reloaded.getEventType()).isEqualTo(PixKeyAuditEventType.CREATED);
    }
}
