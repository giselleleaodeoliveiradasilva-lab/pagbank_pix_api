package br.com.pixkeys.controller;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyAuditEventResponse;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.service.CreatePixKeyResult;
import br.com.pixkeys.service.PixKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pix-keys")
@Tag(name = "Chaves PIX", description = "Cadastro, consulta e inativação de chaves PIX")
public class PixKeyController {

    public static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
    public static final String IDEMPOTENT_REPLAYED_HEADER = "Idempotent-Replayed";

    private final PixKeyService service;

    public PixKeyController(PixKeyService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Cria uma chave PIX",
            description = "Para o tipo RANDOM, omita keyValue: o servidor gera o UUID. Envie um Idempotency-Key "
                    + "(UUID) para poder repetir o pedido com segurança: a repetição devolve a mesma chave, com o "
                    + "header " + IDEMPOTENT_REPLAYED_HEADER + ": true, sem cadastrar de novo.")
    @ApiResponse(responseCode = "201", description = "Chave criada (ou cadastro original repetido)")
    @ApiResponse(responseCode = "400", description = "Dados inválidos ou Idempotency-Key fora do formato UUID")
    @ApiResponse(responseCode = "409", description = "Chave já cadastrada, ou pedido com a mesma Idempotency-Key "
            + "em processamento")
    @ApiResponse(responseCode = "422", description = "Idempotency-Key já usada com outro conteúdo")
    public ResponseEntity<PixKeyResponse> create(
            @Parameter(description = "UUID gerado pelo cliente para tornar o cadastro idempotente por 24 horas")
            @RequestHeader(name = IDEMPOTENCY_KEY_HEADER, required = false) UUID idempotencyKey,
            @Valid @RequestBody CreatePixKeyRequest request) {
        CreatePixKeyResult result = service.create(request, idempotencyKey);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(result.key().id())
                .toUri();

        ResponseEntity.BodyBuilder response = ResponseEntity.created(location);
        if (result.replayed()) {
            response.header(IDEMPOTENT_REPLAYED_HEADER, "true");
        }
        return response.body(result.key());
    }

    @GetMapping
    @Operation(summary = "Lista chaves PIX (paginado)",
            description = "Filtro opcional por status. Ordenação padrão: mais recentes primeiro.")
    @ApiResponse(responseCode = "200", description = "Página de chaves")
    public Page<PixKeyResponse> findAll(
            @Parameter(description = "Filtra por status (ACTIVE ou INACTIVE)")
            @RequestParam(required = false) PixKeyStatus status,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return service.findAll(status, pageable);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Busca chave PIX por ID")
    @ApiResponse(responseCode = "200", description = "Chave encontrada")
    @ApiResponse(responseCode = "404", description = "Chave não encontrada")
    public PixKeyResponse findById(@PathVariable UUID id) {
        return service.findById(id);
    }

    @GetMapping("/by-key/{keyValue}")
    @Operation(summary = "Busca chave PIX pelo valor da chave",
            description = "Telefones começam com '+': envie codificado, ex.: /by-key/%2B5521987654321.")
    @ApiResponse(responseCode = "200", description = "Chave encontrada")
    @ApiResponse(responseCode = "404", description = "Chave não encontrada")
    public PixKeyResponse findByKeyValue(@PathVariable String keyValue) {
        return service.findByKeyValue(keyValue);
    }

    @PatchMapping("/{id}/inactivate")
    @Operation(summary = "Inativa uma chave PIX",
            description = "Inativação lógica: a chave é mantida para auditoria.")
    @ApiResponse(responseCode = "200", description = "Chave inativada")
    @ApiResponse(responseCode = "404", description = "Chave não encontrada")
    @ApiResponse(responseCode = "409", description = "Chave já está inativa")
    public ResponseEntity<PixKeyResponse> inactivate(@PathVariable UUID id) {
        return ResponseEntity.status(HttpStatus.OK).body(service.inactivate(id));
    }

    @GetMapping("/{id}/audit")
    @Operation(summary = "Trilha de auditoria da chave PIX",
            description = "Eventos CREATED e INACTIVATED em ordem cronológica, com o sub do token que fez a "
                    + "operação e o correlation id da requisição. Não traz o valor da chave. Exige o escopo "
                    + "pix-keys:audit.")
    @ApiResponse(responseCode = "200", description = "Eventos da chave")
    @ApiResponse(responseCode = "404", description = "Chave não encontrada")
    public List<PixKeyAuditEventResponse> findAuditTrail(@PathVariable UUID id) {
        return service.findAuditTrail(id);
    }
}
