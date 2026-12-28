package br.com.pixkeys.service;

import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.entity.PixKeyAuditEvent;
import br.com.pixkeys.enums.PixKeyAuditEventType;
import br.com.pixkeys.enums.PixKeyType;
import br.com.pixkeys.mapper.PixKeyMapper;
import br.com.pixkeys.repository.PixKeyAuditEventRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static br.com.pixkeys.support.PixKeyTestFactory.persistedKey;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PixKeyAuditServiceTest {

    private static final String ACTOR = "operator-42";
    private static final UUID CORRELATION_ID = UUID.fromString("0f8c2b8e-4c1d-4f7a-9d5e-3b2a1c0d9e8f");

    @Mock
    private PixKeyAuditEventRepository repository;

    @Mock
    private AuditContext context;

    @Captor
    private ArgumentCaptor<PixKeyAuditEvent> eventCaptor;

    private PixKeyAuditService service;

    @BeforeEach
    void setUp() {
        service = new PixKeyAuditService(repository, context, new PixKeyMapper());
    }

    private void stubContext() {
        when(context.actorSubject()).thenReturn(ACTOR);
        when(context.correlationId()).thenReturn(CORRELATION_ID);
    }

    @Test
    @DisplayName("CREATED: id da chave, autor, correlation id e o mesmo instante do createdAt da chave")
    void recordsCreatedEvent() {
        stubContext();
        PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);

        service.recordCreated(key);

        verify(repository).save(eventCaptor.capture());
        PixKeyAuditEvent event = eventCaptor.getValue();
        assertThat(event.getPixKeyId()).isEqualTo(key.getId());
        assertThat(event.getEventType()).isEqualTo(PixKeyAuditEventType.CREATED);
        assertThat(event.getActorSub()).isEqualTo(ACTOR);
        assertThat(event.getCorrelationId()).isEqualTo(CORRELATION_ID);
        assertThat(event.getOccurredAt()).isEqualTo(key.getCreatedAt());
    }

    @Test
    @DisplayName("INACTIVATED: usa o inactivatedAt da chave")
    void recordsInactivatedEvent() {
        stubContext();
        PixKey key = persistedKey(PixKeyType.EMAIL, "ana@exemplo.com");
        key.inactivate();

        service.recordInactivated(key);

        verify(repository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo(PixKeyAuditEventType.INACTIVATED);
        assertThat(eventCaptor.getValue().getOccurredAt()).isEqualTo(key.getInactivatedAt());
    }

    @Test
    @DisplayName("o evento não carrega o valor da chave em nenhum campo")
    void eventDoesNotCarryKeyValue() {
        stubContext();
        PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);

        service.recordCreated(key);

        verify(repository).save(eventCaptor.capture());
        PixKeyAuditEvent event = eventCaptor.getValue();
        assertThat(List.of(String.valueOf(event.getPixKeyId()), event.getActorSub(),
                String.valueOf(event.getCorrelationId()), event.toString()))
                .noneMatch(field -> field.contains(VALID_CPF));
    }

    @Test
    @DisplayName("sem autor autenticado: a exceção sobe e nada é gravado")
    void missingActorRecordsNothing() {
        when(context.actorSubject()).thenThrow(new IllegalStateException("no subject"));

        assertThatThrownBy(() -> service.recordCreated(persistedKey(PixKeyType.RANDOM, UUID.randomUUID().toString())))
                .isInstanceOf(IllegalStateException.class);
        verify(repository, never()).save(any());
    }

    @Test
    @DisplayName("consulta mapeia os eventos para DTO, na ordem do repositório")
    void findTrailMapsEvents() {
        UUID pixKeyId = UUID.randomUUID();
        PixKeyAuditEvent created = PixKeyAuditEvent.of(pixKeyId, PixKeyAuditEventType.CREATED, ACTOR,
                CORRELATION_ID, Instant.parse("2026-12-28T10:00:00Z"));
        PixKeyAuditEvent inactivated = PixKeyAuditEvent.of(pixKeyId, PixKeyAuditEventType.INACTIVATED, ACTOR,
                null, Instant.parse("2026-12-28T11:00:00Z"));
        when(repository.findByPixKeyIdOrderByOccurredAtAsc(pixKeyId)).thenReturn(List.of(created, inactivated));

        List<PixKeyAuditEventResponse> trail = service.findTrail(pixKeyId);

        assertThat(trail).extracting(PixKeyAuditEventResponse::eventType)
                .containsExactly(PixKeyAuditEventType.CREATED, PixKeyAuditEventType.INACTIVATED);
        assertThat(trail.get(1).correlationId()).isNull();
    }

    @Test
    @DisplayName("gravar exige transação aberta (MANDATORY): o evento nunca é gravado fora da operação")
    void recordingRequiresExistingTransaction() throws NoSuchMethodException {
        for (String method : List.of("recordCreated", "recordInactivated")) {
            Transactional tx = PixKeyAuditService.class.getMethod(method, PixKey.class)
                    .getAnnotation(Transactional.class);
            assertThat(tx.propagation()).as(method).isEqualTo(Propagation.MANDATORY);
        }
    }
}
