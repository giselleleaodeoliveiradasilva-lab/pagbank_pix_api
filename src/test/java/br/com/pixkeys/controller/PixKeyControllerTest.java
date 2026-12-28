package br.com.pixkeys.controller;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyAuditEventType;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;
import br.com.pixkeys.exception.BusinessException;
import br.com.pixkeys.exception.DuplicatePixKeyException;
import br.com.pixkeys.exception.IdempotencyKeyInProgressException;
import br.com.pixkeys.exception.IdempotencyKeyReusedException;
import br.com.pixkeys.exception.PixKeyAlreadyInactiveException;
import br.com.pixkeys.exception.PixKeyNotFoundException;
import br.com.pixkeys.service.CreatePixKeyResult;
import br.com.pixkeys.security.ProblemSecurityHandler;
import br.com.pixkeys.security.SecurityConfig;
import br.com.pixkeys.service.PixKeyService;
import br.com.pixkeys.support.AuthenticatedMockMvcConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PixKeyController.class)
@Import({SecurityConfig.class, ProblemSecurityHandler.class, AuthenticatedMockMvcConfig.class})
@ExtendWith(OutputCaptureExtension.class)
class PixKeyControllerTest {

    private static final String BASE = "/api/v1/pix-keys";
    private static final String MASKED_BY_KEY_PATH = BASE + "/by-key/***";
    private static final String PROBLEMS =
            "https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/blob/main/docs/problems.md#";
    private static final Instant CREATED_AT = Instant.parse("2026-10-12T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PixKeyService service;

    private static PixKeyResponse activeResponse(UUID id, PixKeyType type, String value) {
        return new PixKeyResponse(id, type, value, PixKeyStatus.ACTIVE, CREATED_AT, null);
    }

    private static CreatePixKeyResult created(PixKeyResponse response) {
        return new CreatePixKeyResult(response, false);
    }

    @Nested
    @DisplayName("POST /api/v1/pix-keys")
    class Create {

        @Test
        @DisplayName("201 com Location e corpo; inactivatedAt é omitido quando nulo")
        void createsKey() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), null))
                    .thenReturn(created(activeResponse(id, PixKeyType.CPF, VALID_CPF)));

            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"keyType":"CPF","keyValue":"52998224725"}"""))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", endsWith(BASE + "/" + id)))
                    .andExpect(jsonPath("$.id").value(id.toString()))
                    .andExpect(jsonPath("$.keyType").value("CPF"))
                    .andExpect(jsonPath("$.keyValue").value(VALID_CPF))
                    .andExpect(jsonPath("$.status").value("ACTIVE"))
                    .andExpect(jsonPath("$.inactivatedAt").doesNotExist());
        }

        @Test
        @DisplayName("chave RANDOM sem keyValue é aceita")
        void createsRandomKeyWithoutValue() throws Exception {
            UUID id = UUID.randomUUID();
            String generated = UUID.randomUUID().toString();
            when(service.create(new CreatePixKeyRequest(PixKeyType.RANDOM, null), null))
                    .thenReturn(created(activeResponse(id, PixKeyType.RANDOM, generated)));

            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"keyType":"RANDOM"}"""))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.keyValue").value(generated));
        }

        @Test
        @DisplayName("400: CPF inválido devolve violations no campo keyValue e não chega ao Service")
        void rejectsInvalidCpf() throws Exception {
            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"keyType":"CPF","keyValue":"11111111111"}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "validation-error"))
                    .andExpect(jsonPath("$.title").value("Dados inválidos"))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.instance").value(BASE))
                    .andExpect(jsonPath("$.violations[0].field").value("keyValue"))
                    .andExpect(jsonPath("$.violations[0].message", containsString("CPF inválido")));

            verifyNoInteractions(service);
        }

        @Test
        @DisplayName("400: keyType ausente")
        void rejectsMissingType() throws Exception {
            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"keyValue":"52998224725"}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations[0].field").value("keyType"));

            verifyNoInteractions(service);
        }

        @Test
        @DisplayName("400: JSON malformado")
        void rejectsMalformedJson() throws Exception {
            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{keyType: CPF"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Corpo da requisição ausente ou malformado"));
        }

        @Test
        @DisplayName("400: corpo ausente")
        void rejectsMissingBody() throws Exception {
            mockMvc.perform(post(BASE).contentType(MediaType.APPLICATION_JSON))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail").value("Corpo da requisição ausente ou malformado"));
        }

        @Test
        @DisplayName("400: enum inválido lista os valores aceitos")
        void rejectsUnknownEnumValue() throws Exception {
            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"keyType":"FOO","keyValue":"x"}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("keyType")))
                    .andExpect(jsonPath("$.detail", containsString("EMAIL")));
        }

        @Test
        @DisplayName("400: campo desconhecido (fail-on-unknown-properties)")
        void rejectsUnknownProperty() throws Exception {
            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"keyType":"CPF","keyValue":"52998224725","admin":true}"""))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("admin")));
        }

        @Test
        @DisplayName("409: chave duplicada")
        void duplicateKeyReturnsConflict() throws Exception {
            when(service.create(any(), any())).thenThrow(new DuplicatePixKeyException());

            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"keyType":"CPF","keyValue":"52998224725"}"""))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "duplicate-pix-key"))
                    .andExpect(jsonPath("$.title").value("Chave PIX já cadastrada"))
                    .andExpect(jsonPath("$.detail", containsString("Já existe")));
        }
    }

    @Nested
    @DisplayName("POST com Idempotency-Key")
    class Idempotency {

        private final UUID idempotencyKey = UUID.randomUUID();

        @Test
        @DisplayName("o header chega ao Service; cadastro novo não leva Idempotent-Replayed")
        void passesKeyToService() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.create(new CreatePixKeyRequest(PixKeyType.CPF, VALID_CPF), idempotencyKey))
                    .thenReturn(created(activeResponse(id, PixKeyType.CPF, VALID_CPF)));

            mockMvc.perform(postCpf().header("Idempotency-Key", idempotencyKey.toString()))
                    .andExpect(status().isCreated())
                    .andExpect(header().doesNotExist("Idempotent-Replayed"));
        }

        @Test
        @DisplayName("replay: 201 com o mesmo Location e corpo, mais Idempotent-Replayed: true")
        void replayAddsHeader() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.create(any(), any()))
                    .thenReturn(new CreatePixKeyResult(activeResponse(id, PixKeyType.CPF, VALID_CPF), true));

            mockMvc.perform(postCpf().header("Idempotency-Key", idempotencyKey.toString()))
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", endsWith(BASE + "/" + id)))
                    .andExpect(header().string("Idempotent-Replayed", "true"))
                    .andExpect(jsonPath("$.id").value(id.toString()));
        }

        @Test
        @DisplayName("400: Idempotency-Key fora do formato UUID, sem ecoar o valor e sem chegar ao Service")
        void rejectsNonUuidKey() throws Exception {
            mockMvc.perform(postCpf().header("Idempotency-Key", "52998224725"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "invalid-parameter"))
                    .andExpect(jsonPath("$.detail").value("Valor inválido para o parâmetro 'Idempotency-Key'"))
                    .andExpect(content().string(not(containsString("52998224725"))));

            verifyNoInteractions(service);
        }

        @Test
        @DisplayName("422: Idempotency-Key reutilizada com outro conteúdo")
        void reusedKeyReturnsUnprocessable() throws Exception {
            when(service.create(any(), any())).thenThrow(new IdempotencyKeyReusedException());

            mockMvc.perform(postCpf().header("Idempotency-Key", idempotencyKey.toString()))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "idempotency-key-reused"))
                    .andExpect(jsonPath("$.title").value("Idempotency-Key reutilizada"))
                    .andExpect(jsonPath("$.instance").value(BASE));
        }

        @Test
        @DisplayName("409: outra requisição com a mesma Idempotency-Key em processamento")
        void inProgressReturnsConflict() throws Exception {
            when(service.create(any(), any())).thenThrow(new IdempotencyKeyInProgressException());

            mockMvc.perform(postCpf().header("Idempotency-Key", idempotencyKey.toString()))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "idempotency-key-in-progress"))
                    .andExpect(jsonPath("$.title").value("Idempotency-Key em processamento"));
        }

        private MockHttpServletRequestBuilder postCpf() {
            return post(BASE)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                            {"keyType":"CPF","keyValue":"52998224725"}""");
        }

        @Test
        @DisplayName("415: Content-Type não suportado")
        void unsupportedMediaType() throws Exception {
            mockMvc.perform(post(BASE).contentType(MediaType.TEXT_PLAIN).content("x"))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(jsonPath("$.detail", containsString("application/json")));
        }
    }

    @Nested
    @DisplayName("GET /api/v1/pix-keys")
    class FindAll {

        @Test
        @DisplayName("200 com página no formato estável (content + page) e paginação padrão")
        void listsWithDefaultPaging() throws Exception {
            UUID id = UUID.randomUUID();
            PixKeyResponse item = activeResponse(id, PixKeyType.CPF, VALID_CPF);
            when(service.findAll(isNull(), any(Pageable.class)))
                    .thenReturn(new PageImpl<>(List.of(item), PageRequest.of(0, 10), 1));

            mockMvc.perform(get(BASE))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[0].id").value(id.toString()))
                    .andExpect(jsonPath("$.page.totalElements").value(1))
                    .andExpect(jsonPath("$.page.number").value(0));

            ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
            verify(service).findAll(isNull(), pageable.capture());
            assertThat(pageable.getValue().getPageSize()).isEqualTo(10);
            assertThat(pageable.getValue().getSort().getOrderFor("createdAt"))
                    .extracting(Sort.Order::getDirection).isEqualTo(Sort.Direction.DESC);
        }

        @Test
        @DisplayName("repassa o filtro de status")
        void passesStatusFilter() throws Exception {
            when(service.findAll(any(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

            mockMvc.perform(get(BASE).param("status", "INACTIVE")).andExpect(status().isOk());

            verify(service).findAll(any(PixKeyStatus.class), any(Pageable.class));
            ArgumentCaptor<PixKeyStatus> status = ArgumentCaptor.forClass(PixKeyStatus.class);
            verify(service).findAll(status.capture(), any(Pageable.class));
            assertThat(status.getValue()).isEqualTo(PixKeyStatus.INACTIVE);
        }

        @Test
        @DisplayName("400: status inválido")
        void rejectsInvalidStatus() throws Exception {
            mockMvc.perform(get(BASE).param("status", "XYZ"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("'status'")));

            verifyNoInteractions(service);
        }

        @ParameterizedTest(name = "size={0} chega ao Service como {1}")
        @DisplayName("o limite de 100 vem da configuração do Boot, não de código no controller")
        @CsvSource({"1000, 100", "101, 100", "100, 100", "1, 1"})
        void capsPageSizeAt100(String requested, int expected) throws Exception {
            when(service.findAll(any(), any(Pageable.class))).thenReturn(new PageImpl<>(List.of()));

            mockMvc.perform(get(BASE).param("size", requested)).andExpect(status().isOk());

            ArgumentCaptor<Pageable> pageable = ArgumentCaptor.forClass(Pageable.class);
            verify(service).findAll(isNull(), pageable.capture());
            assertThat(pageable.getValue().getPageSize()).isEqualTo(expected);
        }
    }

    @Nested
    @DisplayName("GET por id e por valor da chave")
    class FindOne {

        @Test
        void findsById() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.findById(id)).thenReturn(activeResponse(id, PixKeyType.CPF, VALID_CPF));

            mockMvc.perform(get(BASE + "/{id}", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id.toString()));
        }

        @Test
        @DisplayName("404: chave inexistente")
        void notFoundById() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.findById(id)).thenThrow(PixKeyNotFoundException.byId(id));

            mockMvc.perform(get(BASE + "/{id}", id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.status").value(404))
                    .andExpect(jsonPath("$.detail", containsString(id.toString())))
                    .andExpect(jsonPath("$.instance").value(BASE + "/" + id));
        }

        @Test
        @DisplayName("400: UUID inválido no path")
        void invalidUuid() throws Exception {
            mockMvc.perform(get(BASE + "/nao-e-uuid"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.detail", containsString("'id'")));

            verifyNoInteractions(service);
        }

        @Test
        @DisplayName("by-key: telefone com '+' literal chega intacto ao Service")
        void findsByKeyWithLiteralPlus() throws Exception {
            String phone = "+5521987654321";
            when(service.findByKeyValue(phone))
                    .thenReturn(activeResponse(UUID.randomUUID(), PixKeyType.PHONE, phone));

            mockMvc.perform(get(URI.create(BASE + "/by-key/" + phone)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.keyValue").value(phone));
        }

        @Test
        @DisplayName("by-key: telefone com '%2B' codificado também chega como '+'")
        void findsByKeyWithEncodedPlus() throws Exception {
            String phone = "+5521987654321";
            when(service.findByKeyValue(phone))
                    .thenReturn(activeResponse(UUID.randomUUID(), PixKeyType.PHONE, phone));

            mockMvc.perform(get(URI.create(BASE + "/by-key/%2B5521987654321")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.keyValue").value(phone));
        }

        @Test
        @DisplayName("by-key: 404 sem vazar o valor pesquisado")
        void notFoundByKey() throws Exception {
            when(service.findByKeyValue(VALID_CPF)).thenThrow(PixKeyNotFoundException.byKeyValue());

            mockMvc.perform(get(BASE + "/by-key/" + VALID_CPF))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.detail", org.hamcrest.Matchers.not(containsString(VALID_CPF))));
        }
    }

    @Nested
    @DisplayName("GET /api/v1/pix-keys/{id}/audit")
    class AuditTrail {

        @Test
        @DisplayName("200 com os eventos da chave, sem o valor da chave")
        void returnsEvents() throws Exception {
            UUID id = UUID.randomUUID();
            UUID correlationId = UUID.randomUUID();
            when(service.findAuditTrail(id)).thenReturn(List.of(new PixKeyAuditEventResponse(UUID.randomUUID(), id,
                    PixKeyAuditEventType.CREATED, "operator-42", correlationId, CREATED_AT)));

            mockMvc.perform(get(BASE + "/{id}/audit", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].pixKeyId").value(id.toString()))
                    .andExpect(jsonPath("$[0].eventType").value("CREATED"))
                    .andExpect(jsonPath("$[0].actorSub").value("operator-42"))
                    .andExpect(jsonPath("$[0].correlationId").value(correlationId.toString()))
                    .andExpect(jsonPath("$[0].occurredAt").value("2026-10-12T10:00:00Z"))
                    .andExpect(jsonPath("$[0].keyValue").doesNotExist());
        }

        @Test
        @DisplayName("404 pix-key-not-found para chave inexistente")
        void unknownKey() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.findAuditTrail(id)).thenThrow(PixKeyNotFoundException.byId(id));

            mockMvc.perform(get(BASE + "/{id}/audit", id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "pix-key-not-found"));
        }
    }

    @Nested
    @DisplayName("PATCH /api/v1/pix-keys/{id}/inactivate")
    class Inactivate {

        @Test
        void inactivates() throws Exception {
            UUID id = UUID.randomUUID();
            PixKeyResponse inactive = new PixKeyResponse(
                    id, PixKeyType.CPF, VALID_CPF, PixKeyStatus.INACTIVE, CREATED_AT, CREATED_AT.plusSeconds(60));
            when(service.inactivate(id)).thenReturn(inactive);

            mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("INACTIVE"))
                    .andExpect(jsonPath("$.inactivatedAt").exists());
        }

        @Test
        @DisplayName("409: já inativa")
        void alreadyInactive() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.inactivate(id)).thenThrow(new PixKeyAlreadyInactiveException(id));

            mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail", containsString("já está inativa")));
        }

        @Test
        @DisplayName("404: inexistente")
        void notFound() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.inactivate(id)).thenThrow(PixKeyNotFoundException.byId(id));

            mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("409: conflito de concorrência otimista")
        void optimisticLockConflict() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.inactivate(id)).thenThrow(new ObjectOptimisticLockingFailureException(PixKey.class, id));

            mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail", containsString("alterada por outra requisição")));
        }
    }

    @Nested
    @DisplayName("erros transversais (GlobalExceptionHandler)")
    class CrossCutting {

        @Test
        @DisplayName("500: erro inesperado devolve mensagem genérica, sem vazar detalhes")
        void unexpectedErrorDoesNotLeakDetails() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.findById(id)).thenThrow(new IllegalStateException("senha-do-banco=123"));

            mockMvc.perform(get(BASE + "/{id}", id))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.detail", containsString("Erro interno inesperado")))
                    .andExpect(jsonPath("$.detail", org.hamcrest.Matchers.not(containsString("senha"))));
        }

        @Test
        @DisplayName("422: BusinessException sem handler específico não vira 500")
        void unmappedBusinessExceptionIsUnprocessable() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.findById(id)).thenThrow(new BusinessException("regra nova violada") { });

            mockMvc.perform(get(BASE + "/{id}", id))
                    .andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.detail").value("regra nova violada"));
        }

        @Test
        @DisplayName("405: método não suportado sai no formato Problem Details")
        void methodNotAllowed() throws Exception {
            mockMvc.perform(delete(BASE + "/{id}", UUID.randomUUID()))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(jsonPath("$.status").value(405))
                    .andExpect(jsonPath("$.detail", containsString("Método HTTP")));
        }

        @Test
        @DisplayName("404: rota inexistente sai no formato Problem Details")
        void unknownRoute() throws Exception {
            mockMvc.perform(get("/api/v1/rota-inexistente"))
                    .andExpect(status().isNotFound())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "resource-not-found"))
                    .andExpect(jsonPath("$.title").value("Recurso não encontrado"))
                    .andExpect(jsonPath("$.timestamp").exists());
        }

        @Test
        @DisplayName("RFC 9457: type, title, status, detail, instance e timestamp, em application/problem+json")
        void problemDetailsContract() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.inactivate(id)).thenThrow(new PixKeyAlreadyInactiveException(id));

            mockMvc.perform(patch(BASE + "/{id}/inactivate", id).accept(MediaType.APPLICATION_JSON))
                    .andExpect(status().isConflict())
                    .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "pix-key-already-inactive"))
                    .andExpect(jsonPath("$.title").value("Chave PIX já inativa"))
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.detail", containsString("já está inativa")))
                    .andExpect(jsonPath("$.instance").value(BASE + "/" + id + "/inactivate"))
                    .andExpect(jsonPath("$.timestamp").exists())
                    .andExpect(jsonPath("$.violations").doesNotExist());
        }

        @Test
        @DisplayName("405: mantém o header Allow ao responder com Problem Details")
        void methodNotAllowedKeepsAllowHeader() throws Exception {
            mockMvc.perform(delete(BASE + "/{id}", UUID.randomUUID()))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(header().exists("Allow"))
                    .andExpect(jsonPath("$.type").value(PROBLEMS + "method-not-allowed"));
        }

        @ParameterizedTest(name = "{0} tem type próprio")
        @DisplayName("cada conflito 409 tem um type diferente, para o cliente distinguir sem ler o texto")
        @CsvSource({"duplicate, duplicate-pix-key", "inactive, pix-key-already-inactive",
                "concurrency, concurrent-modification"})
        void conflictsHaveDistinctTypes(String scenario, String slug) throws Exception {
            UUID id = UUID.randomUUID();
            RuntimeException ex = switch (scenario) {
                case "duplicate" -> new DuplicatePixKeyException();
                case "inactive" -> new PixKeyAlreadyInactiveException(id);
                default -> new ObjectOptimisticLockingFailureException(PixKey.class, id);
            };
            when(service.inactivate(id)).thenThrow(ex);

            mockMvc.perform(patch(BASE + "/{id}/inactivate", id))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.type").value(PROBLEMS + slug));
        }
    }

    @Nested
    @DisplayName("dados pessoais: o valor da chave não vaza no log nem no corpo do erro")
    class PersonalData {

        @ParameterizedTest(name = "404 por valor ({0}): path mascarado na resposta e no log")
        @ValueSource(strings = {VALID_CPF, "ana@exemplo.com", "+5521987654321"})
        void notFoundByKeyMasksValue(String keyValue, CapturedOutput output) throws Exception {
            when(service.findByKeyValue(keyValue)).thenThrow(PixKeyNotFoundException.byKeyValue());

            mockMvc.perform(get(URI.create(BASE + "/by-key/" + keyValue)))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.instance").value(MASKED_BY_KEY_PATH))
                    .andExpect(content().string(not(containsString(keyValue))));

            assertThat(output.getAll())
                    .contains("path=" + MASKED_BY_KEY_PATH)
                    .doesNotContain(keyValue);
        }

        @Test
        @DisplayName("404 por valor com '+' codificado (%2B): nem a forma codificada aparece")
        void notFoundByEncodedPhoneMasksValue(CapturedOutput output) throws Exception {
            when(service.findByKeyValue("+5521987654321")).thenThrow(PixKeyNotFoundException.byKeyValue());

            mockMvc.perform(get(URI.create(BASE + "/by-key/%2B5521987654321")))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.instance").value(MASKED_BY_KEY_PATH))
                    .andExpect(content().string(not(containsString("5521987654321"))));

            assertThat(output.getAll()).doesNotContain("5521987654321");
        }

        @Test
        @DisplayName("500 por valor: o log de erro e a resposta trazem o path mascarado")
        void unexpectedErrorByKeyMasksValue(CapturedOutput output) throws Exception {
            when(service.findByKeyValue(VALID_CPF)).thenThrow(new IllegalStateException("falha"));

            mockMvc.perform(get(BASE + "/by-key/" + VALID_CPF))
                    .andExpect(status().isInternalServerError())
                    .andExpect(jsonPath("$.instance").value(MASKED_BY_KEY_PATH))
                    .andExpect(content().string(not(containsString(VALID_CPF))));

            assertThat(output.getAll())
                    .contains("Unexpected error on " + MASKED_BY_KEY_PATH)
                    .doesNotContain(VALID_CPF);
        }

        @Test
        @DisplayName("rota inexistente abaixo de /by-key também é mascarada")
        void unknownRouteUnderByKeyMasksValue(CapturedOutput output) throws Exception {
            mockMvc.perform(get(BASE + "/by-key/ana@exemplo.com/extra"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.instance").value(MASKED_BY_KEY_PATH))
                    .andExpect(content().string(not(containsString("ana@exemplo.com"))));

            assertThat(output.getAll()).doesNotContain("ana@exemplo.com");
        }

        @Test
        @DisplayName("400 de validação por e-mail: as violations não repetem o valor enviado")
        void validationViolationsDoNotEchoValue() throws Exception {
            String invalidEmail = "ana.sem.arroba.exemplo.com";

            mockMvc.perform(post(BASE)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"keyType\":\"EMAIL\",\"keyValue\":\"" + invalidEmail + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations[0].field").value("keyValue"))
                    .andExpect(content().string(not(containsString(invalidEmail))));
        }

        @Test
        @DisplayName("rotas sem dado pessoal mantêm o path original (o id não é mascarado)")
        void pathWithIdIsNotMasked() throws Exception {
            UUID id = UUID.randomUUID();
            when(service.findById(id)).thenThrow(PixKeyNotFoundException.byId(id));

            mockMvc.perform(get(BASE + "/{id}", id))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.instance").value(BASE + "/" + id));
        }
    }
}
