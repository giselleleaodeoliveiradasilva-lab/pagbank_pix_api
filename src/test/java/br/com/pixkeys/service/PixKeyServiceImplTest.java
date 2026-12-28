package br.com.pixkeys.service;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.entity.IdempotencyKey;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyAuditEventType;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;
import br.com.pixkeys.exception.DuplicatePixKeyException;
import br.com.pixkeys.exception.IdempotencyKeyInProgressException;
import br.com.pixkeys.exception.IdempotencyKeyReusedException;
import br.com.pixkeys.exception.PixKeyAlreadyInactiveException;
import br.com.pixkeys.exception.PixKeyNotFoundException;
import br.com.pixkeys.mapper.PixKeyMapper;
import br.com.pixkeys.observability.PixKeyMetrics;
import br.com.pixkeys.repository.PixKeyRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static br.com.pixkeys.support.PixKeyTestFactory.persistedKey;
import static br.com.pixkeys.support.PixKeyTestFactory.simulatePersist;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PixKeyServiceImplTest {

    @Mock
    private PixKeyRepository repository;

    @Mock
    private IdempotencyService idempotency;

    @Mock
    private PixKeyAuditService audit;

    @Captor
    private ArgumentCaptor<PixKey> keyCaptor;

    private PixKeyServiceImpl service;

    private SimpleMeterRegistry meterRegistry;

    @BeforeEach
    void setUp() {
        // Mapper e métricas reais: são classes puras e baratas, então mockar só esconderia bugs de integração.
        meterRegistry = new SimpleMeterRegistry();
        service = new PixKeyServiceImpl(repository, new PixKeyMapper(), new PixKeyMetrics(meterRegistry), idempotency,
                audit);
    }

    private double counter(String name, PixKeyType type) {
        return meterRegistry.get(name).tag("type", type.name()).counter().count();
    }

    @Nested
    @DisplayName("métricas de negócio")
    class Metrics {

        @Test
        @DisplayName("cadastro incrementa pix.keys.registrations só no tipo da chave")
        void creationIncrementsCreatedCounterForType() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            stubSaveAndFlushAssigningId();

            service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null);

            assertThat(counter("pix.keys.registrations", PixKeyType.CPF)).isEqualTo(1.0);
            assertThat(counter("pix.keys.registrations", PixKeyType.EMAIL)).isZero();
        }

        @Test
        @DisplayName("cadastro duplicado não conta como criado")
        void duplicateDoesNotIncrementCreatedCounter() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(true);

            assertThatThrownBy(() -> service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null))
                    .isInstanceOf(DuplicatePixKeyException.class);

            assertThat(counter("pix.keys.registrations", PixKeyType.CPF)).isZero();
        }

        @Test
        @DisplayName("inativação incrementa pix.keys.inactivations no tipo da chave; repetir não conta de novo")
        void inactivationIncrementsInactivatedCounterOnce() {
            PixKey key = persistedKey(PixKeyType.PHONE, "+5521987654321");
            when(repository.findById(key.getId())).thenReturn(Optional.of(key));

            service.inactivate(key.getId());
            assertThatThrownBy(() -> service.inactivate(key.getId()))
                    .isInstanceOf(PixKeyAlreadyInactiveException.class);

            assertThat(counter("pix.keys.inactivations", PixKeyType.PHONE)).isEqualTo(1.0);
        }

        @Test
        @DisplayName("todos os tipos são registrados zerados desde o início, e o valor da chave nunca vira tag")
        void countersExistForEveryTypeWithOnlyTypeTag() {
            assertThat(meterRegistry.find("pix.keys.registrations").counters()).hasSize(PixKeyType.values().length);
            assertThat(meterRegistry.getMeters())
                    .allSatisfy(meter -> assertThat(meter.getId().getTags())
                            .extracting(tag -> tag.getKey())
                            .isSubsetOf("type"));
        }
    }

    private void stubSaveAndFlushAssigningId() {
        when(repository.saveAndFlush(any(PixKey.class)))
                .thenAnswer(invocation -> simulatePersist(invocation.getArgument(0)));
    }

    @Nested
    @DisplayName("create")
    class Create {

        @Test
        @DisplayName("cria chave CPF ativa e devolve o DTO")
        void createsCpfKey() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            stubSaveAndFlushAssigningId();

            PixKeyResponse response = service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null).key();

            assertThat(response.id()).isNotNull();
            assertThat(response.keyType()).isEqualTo(PixKeyType.CPF);
            assertThat(response.keyValue()).isEqualTo(VALID_CPF);
            assertThat(response.status()).isEqualTo(PixKeyStatus.ACTIVE);
            assertThat(response.createdAt()).isNotNull();
            assertThat(response.inactivatedAt()).isNull();

            verify(repository).saveAndFlush(keyCaptor.capture());
            assertThat(keyCaptor.getValue().getKeyValue()).isEqualTo(VALID_CPF);
        }

        @Test
        @DisplayName("normaliza o e-mail para minúsculas antes de checar duplicidade e salvar")
        void normalizesEmail() {
            when(repository.existsByKeyValue("ana@exemplo.com")).thenReturn(false);
            stubSaveAndFlushAssigningId();

            PixKeyResponse response =
                    service.create(new CreatePixKeyRequest(PixKeyType.EMAIL, "Ana@Exemplo.COM"), null).key();

            assertThat(response.keyValue()).isEqualTo("ana@exemplo.com");
            verify(repository).saveAndFlush(keyCaptor.capture());
            assertThat(keyCaptor.getValue().getKeyValue()).isEqualTo("ana@exemplo.com");
        }

        @Test
        @DisplayName("remove espaços nas pontas antes de checar duplicidade e salvar")
        void trimsValueBeforeSaving() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            stubSaveAndFlushAssigningId();

            PixKeyResponse response =
                    service.create(new CreatePixKeyRequest(PixKeyType.CPF, "  " + VALID_CPF + " "), null).key();

            assertThat(response.keyValue()).isEqualTo(VALID_CPF);
            verify(repository).existsByKeyValue(VALID_CPF);
        }

        @Test
        @DisplayName("RANDOM: o servidor gera um UUID válido")
        void generatesUuidForRandomKey() {
            when(repository.existsByKeyValue(anyString())).thenReturn(false);
            stubSaveAndFlushAssigningId();

            PixKeyResponse response = service.create(new CreatePixKeyRequest(PixKeyType.RANDOM, null), null).key();

            assertThat(response.keyType()).isEqualTo(PixKeyType.RANDOM);
            assertThatCode(() -> UUID.fromString(response.keyValue())).doesNotThrowAnyException();
            verify(repository).existsByKeyValue(response.keyValue());
        }

        @Test
        @DisplayName("RANDOM: ignora qualquer valor enviado pelo cliente")
        void ignoresClientValueForRandomKey() {
            when(repository.existsByKeyValue(anyString())).thenReturn(false);
            stubSaveAndFlushAssigningId();

            PixKeyResponse response =
                    service.create(new CreatePixKeyRequest(PixKeyType.RANDOM, "valor-do-cliente"), null).key();

            assertThat(response.keyValue()).isNotEqualTo("valor-do-cliente");
        }

        @Test
        @DisplayName("duplicada: lança exceção e não tenta gravar")
        void rejectsDuplicate() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(true);

            assertThatThrownBy(() -> service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null))
                    .isInstanceOf(DuplicatePixKeyException.class);

            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("corrida: a constraint única do banco também vira DuplicatePixKeyException")
        void translatesUniqueConstraintViolation() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            when(repository.saveAndFlush(any(PixKey.class)))
                    .thenThrow(new DataIntegrityViolationException("uk_pix_keys_key_value"));

            assertThatThrownBy(() -> service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null))
                    .isInstanceOf(DuplicatePixKeyException.class);
        }
    }

    @Nested
    @DisplayName("findAll")
    class FindAll {

        private final Pageable pageable = PageRequest.of(0, 10);

        @Test
        @DisplayName("sem filtro: consulta todas")
        void withoutStatusFilter() {
            PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);
            when(repository.findAll(pageable)).thenReturn(new PageImpl<>(List.of(key), pageable, 1));

            Page<PixKeyResponse> result = service.findAll(null, pageable);

            assertThat(result.getTotalElements()).isEqualTo(1);
            assertThat(result.getContent()).singleElement()
                    .extracting(PixKeyResponse::id).isEqualTo(key.getId());
            verify(repository, never()).findByStatus(any(), any());
        }

        @Test
        @DisplayName("com filtro: consulta por status")
        void withStatusFilter() {
            PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);
            key.inactivate();
            when(repository.findByStatus(PixKeyStatus.INACTIVE, pageable))
                    .thenReturn(new PageImpl<>(List.of(key), pageable, 1));

            Page<PixKeyResponse> result = service.findAll(PixKeyStatus.INACTIVE, pageable);

            assertThat(result.getContent()).singleElement()
                    .extracting(PixKeyResponse::status).isEqualTo(PixKeyStatus.INACTIVE);
            verify(repository, never()).findAll(any(Pageable.class));
        }
    }

    @Nested
    @DisplayName("findById")
    class FindById {

        @Test
        void returnsKeyWhenFound() {
            PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);
            when(repository.findById(key.getId())).thenReturn(Optional.of(key));

            PixKeyResponse response = service.findById(key.getId());

            assertThat(response.id()).isEqualTo(key.getId());
            assertThat(response.keyValue()).isEqualTo(VALID_CPF);
        }

        @Test
        void throwsWhenNotFound() {
            UUID id = UUID.randomUUID();
            when(repository.findById(id)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findById(id))
                    .isInstanceOf(PixKeyNotFoundException.class)
                    .hasMessageContaining(id.toString());
        }
    }

    @Nested
    @DisplayName("findByKeyValue")
    class FindByKeyValue {

        @Test
        @DisplayName("normaliza o valor da consulta (case-insensitive)")
        void normalizesBeforeQuerying() {
            PixKey key = persistedKey(PixKeyType.EMAIL, "ana@exemplo.com");
            when(repository.findByKeyValue("ana@exemplo.com")).thenReturn(Optional.of(key));

            PixKeyResponse response = service.findByKeyValue("  ANA@Exemplo.com ");

            assertThat(response.id()).isEqualTo(key.getId());
        }

        @Test
        @DisplayName("não encontrada: a mensagem não vaza o valor pesquisado")
        void throwsWithoutLeakingValue() {
            when(repository.findByKeyValue(VALID_CPF)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.findByKeyValue(VALID_CPF))
                    .isInstanceOf(PixKeyNotFoundException.class)
                    .message().doesNotContain(VALID_CPF);
        }
    }

    @Nested
    @DisplayName("inactivate")
    class Inactivate {

        @Test
        @DisplayName("inativa chave ativa; a persistência acontece por dirty checking (sem save)")
        void inactivatesActiveKey() {
            PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);
            when(repository.findById(key.getId())).thenReturn(Optional.of(key));

            PixKeyResponse response = service.inactivate(key.getId());

            assertThat(response.status()).isEqualTo(PixKeyStatus.INACTIVE);
            assertThat(response.inactivatedAt()).isNotNull();
            assertThat(key.isActive()).isFalse();
            verify(repository, never()).save(any());
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        void throwsWhenAlreadyInactive() {
            PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);
            key.inactivate();
            when(repository.findById(key.getId())).thenReturn(Optional.of(key));

            assertThatThrownBy(() -> service.inactivate(key.getId()))
                    .isInstanceOf(PixKeyAlreadyInactiveException.class)
                    .hasMessageContaining(key.getId().toString());
        }

        @Test
        void throwsWhenNotFound() {
            UUID id = UUID.randomUUID();
            when(repository.findById(id)).thenReturn(Optional.empty());

            assertThatThrownBy(() -> service.inactivate(id))
                    .isInstanceOf(PixKeyNotFoundException.class);
        }
    }

    @Nested
    @DisplayName("trilha de auditoria")
    class AuditTrail {

        @Test
        @DisplayName("cadastro grava o evento CREATED depois de a chave ser gravada, com a chave já com id")
        void creationRecordsCreatedEventAfterPersist() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            stubSaveAndFlushAssigningId();

            PixKeyResponse response = service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null).key();

            InOrder order = inOrder(repository, audit);
            order.verify(repository).saveAndFlush(any(PixKey.class));
            order.verify(audit).recordCreated(keyCaptor.capture());
            assertThat(keyCaptor.getValue().getId()).isEqualTo(response.id());
        }

        @Test
        @DisplayName("falha ao gravar o evento: a exceção sobe (e a transação desfaz a chave) e nada é contado")
        void auditFailurePropagates() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            stubSaveAndFlushAssigningId();
            doThrow(new IllegalStateException("audit down")).when(audit).recordCreated(any());

            assertThatThrownBy(() -> service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null))
                    .isInstanceOf(IllegalStateException.class);

            assertThat(counter("pix.keys.registrations", PixKeyType.CPF)).isZero();
        }

        @Test
        @DisplayName("cadastro duplicado não grava evento")
        void duplicateRecordsNothing() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(true);

            assertThatThrownBy(() -> service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null))
                    .isInstanceOf(DuplicatePixKeyException.class);

            verifyNoInteractions(audit);
        }

        @Test
        @DisplayName("replay da Idempotency-Key não grava evento: nada foi criado")
        void replayRecordsNothing() {
            UUID idempotencyKey = UUID.randomUUID();
            PixKey original = persistedKey(PixKeyType.CPF, VALID_CPF);
            when(idempotency.findPixKeyId(idempotencyKey)).thenReturn(Optional.of(original.getId()));
            when(repository.findById(original.getId())).thenReturn(Optional.of(original));

            service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), idempotencyKey);

            verifyNoInteractions(audit);
        }

        @Test
        @DisplayName("inativação grava o evento INACTIVATED com a chave já inativa")
        void inactivationRecordsInactivatedEvent() {
            PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);
            when(repository.findById(key.getId())).thenReturn(Optional.of(key));

            service.inactivate(key.getId());

            verify(audit).recordInactivated(keyCaptor.capture());
            assertThat(keyCaptor.getValue().isActive()).isFalse();
            assertThat(keyCaptor.getValue().getInactivatedAt()).isNotNull();
        }

        @Test
        @DisplayName("inativar chave já inativa não grava evento")
        void alreadyInactiveRecordsNothing() {
            PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);
            key.inactivate();
            when(repository.findById(key.getId())).thenReturn(Optional.of(key));

            assertThatThrownBy(() -> service.inactivate(key.getId()))
                    .isInstanceOf(PixKeyAlreadyInactiveException.class);

            verifyNoInteractions(audit);
        }

        @Test
        @DisplayName("consulta da trilha: devolve os eventos da chave")
        void findAuditTrailDelegates() {
            UUID id = UUID.randomUUID();
            PixKeyAuditEventResponse event = new PixKeyAuditEventResponse(UUID.randomUUID(), id,
                    PixKeyAuditEventType.CREATED, "user", UUID.randomUUID(), Instant.now());
            when(repository.existsById(id)).thenReturn(true);
            when(audit.findTrail(id)).thenReturn(List.of(event));

            assertThat(service.findAuditTrail(id)).containsExactly(event);
        }

        @Test
        @DisplayName("consulta da trilha de chave inexistente: PixKeyNotFoundException, sem consultar a trilha")
        void findAuditTrailOfUnknownKey() {
            UUID id = UUID.randomUUID();
            when(repository.existsById(id)).thenReturn(false);

            assertThatThrownBy(() -> service.findAuditTrail(id))
                    .isInstanceOf(PixKeyNotFoundException.class)
                    .hasMessageContaining(id.toString());
            verifyNoInteractions(audit);
        }
    }

    @Nested
    @DisplayName("Idempotency-Key")
    class Idempotency {

        private final UUID idempotencyKey = UUID.randomUUID();

        @Test
        @DisplayName("chave nova: reserva a Idempotency-Key antes de gravar e a completa com o id da chave criada")
        void newKeyReservesThenCompletes() {
            IdempotencyKey reservation = IdempotencyKey.reserve(idempotencyKey, Instant.now());
            when(idempotency.findPixKeyId(idempotencyKey)).thenReturn(Optional.empty());
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            when(idempotency.reserve(idempotencyKey)).thenReturn(reservation);
            stubSaveAndFlushAssigningId();

            CreatePixKeyResult result =
                    service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), idempotencyKey);

            assertThat(result.replayed()).isFalse();
            assertThat(reservation.getPixKeyId()).isEqualTo(result.key().id());
            InOrder order = inOrder(idempotency, repository);
            order.verify(idempotency).reserve(idempotencyKey);
            order.verify(repository).existsByKeyValue(VALID_CPF);
            order.verify(repository).saveAndFlush(any(PixKey.class));
        }

        /*
         * Reproduz a corrida vista na CI: a outra requisição com a mesma Idempotency-Key gravou o CPF logo depois da
         * consulta à Idempotency-Key. Se a checagem de duplicidade viesse antes da reserva, a resposta seria
         * "chave duplicada"; com a reserva antes, é "em processamento", e o retry recebe o replay.
         */
        @Test
        @DisplayName("reserva recusada (requisição concorrente): em processamento, antes da checagem de duplicidade")
        void concurrentReservationIsRejectedBeforeDuplicateCheck() {
            when(idempotency.findPixKeyId(idempotencyKey)).thenReturn(Optional.empty());
            when(idempotency.reserve(idempotencyKey)).thenThrow(new IdempotencyKeyInProgressException());

            assertThatThrownBy(() -> service.create(
                    new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), idempotencyKey))
                    .isInstanceOf(IdempotencyKeyInProgressException.class);

            verify(repository, never()).existsByKeyValue(any());
            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("mesmo pedido de novo: devolve a chave original como replay, sem gravar nem contar como cadastro")
        void samePayloadIsReplayed() {
            PixKey original = persistedKey(PixKeyType.EMAIL, "ana@exemplo.com");
            when(idempotency.findPixKeyId(idempotencyKey)).thenReturn(Optional.of(original.getId()));
            when(repository.findById(original.getId())).thenReturn(Optional.of(original));

            // Mesmo e-mail com outra caixa e espaços: depois de normalizado, é o mesmo pedido.
            CreatePixKeyResult result =
                    service.create(new CreatePixKeyRequest(PixKeyType.EMAIL, " Ana@Exemplo.COM "), idempotencyKey);

            assertThat(result.replayed()).isTrue();
            assertThat(result.key().id()).isEqualTo(original.getId());
            verify(repository, never()).saveAndFlush(any());
            verify(idempotency, never()).reserve(any());
            assertThat(counter("pix.keys.registrations", PixKeyType.EMAIL)).isZero();
            assertThat(meterRegistry.get("pix.keys.idempotent.replays").counter().count()).isEqualTo(1.0);
        }

        @Test
        @DisplayName("RANDOM repetido: basta o tipo bater, porque o valor é gerado pelo servidor")
        void randomReplayMatchesByType() {
            PixKey original = persistedKey(PixKeyType.RANDOM, UUID.randomUUID().toString());
            when(idempotency.findPixKeyId(idempotencyKey)).thenReturn(Optional.of(original.getId()));
            when(repository.findById(original.getId())).thenReturn(Optional.of(original));

            CreatePixKeyResult result =
                    service.create(new CreatePixKeyRequest(PixKeyType.RANDOM, null), idempotencyKey);

            assertThat(result.replayed()).isTrue();
            assertThat(result.key().keyValue()).isEqualTo(original.getKeyValue());
        }

        @Test
        @DisplayName("mesma Idempotency-Key com outro valor ou outro tipo: IdempotencyKeyReusedException")
        void differentPayloadIsRejected() {
            PixKey original = persistedKey(PixKeyType.CPF, VALID_CPF);
            when(idempotency.findPixKeyId(idempotencyKey)).thenReturn(Optional.of(original.getId()));
            when(repository.findById(original.getId())).thenReturn(Optional.of(original));

            assertThatThrownBy(() -> service.create(
                    new CreatePixKeyRequest(PixKeyType.CPF, "11144477735"), idempotencyKey))
                    .isInstanceOf(IdempotencyKeyReusedException.class);
            assertThatThrownBy(() -> service.create(
                    new CreatePixKeyRequest(PixKeyType.RANDOM, null), idempotencyKey))
                    .isInstanceOf(IdempotencyKeyReusedException.class);

            verify(repository, never()).saveAndFlush(any());
        }

        @Test
        @DisplayName("sem Idempotency-Key: o fluxo não consulta nem grava nada de idempotência")
        void withoutKeyIdempotencyIsNotTouched() {
            when(repository.existsByKeyValue(VALID_CPF)).thenReturn(false);
            stubSaveAndFlushAssigningId();

            service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null);

            verifyNoInteractions(idempotency);
        }
    }
}
