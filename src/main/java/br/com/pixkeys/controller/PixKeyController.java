package br.com.pixkeys.controller;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.service.PixKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/pix-keys")
@Tag(name = "Chaves PIX", description = "Cadastro, consulta e inativação de chaves PIX")
public class PixKeyController {

    private final PixKeyService service;

    public PixKeyController(PixKeyService service) {
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Cria uma chave PIX",
            description = "Para o tipo RANDOM, omita keyValue: o servidor gera o UUID.")
    @ApiResponse(responseCode = "201", description = "Chave criada")
    @ApiResponse(responseCode = "400", description = "Dados inválidos")
    @ApiResponse(responseCode = "409", description = "Chave já cadastrada")
    public ResponseEntity<PixKeyResponse> create(@Valid @RequestBody CreatePixKeyRequest request) {
        PixKeyResponse created = service.create(request);

        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();

        return ResponseEntity.created(location).body(created);
    }

    @GetMapping
    @Operation(summary = "Lista chaves PIX (paginado)",
            description = "Filtro opcional por status. Ordenação padrão: mais recentes primeiro.")
    @ApiResponse(responseCode = "200", description = "Página de chaves")
    public Page<PixKeyResponse> findAll(
            @Parameter(description = "Filtra por status (ACTIVE ou INACTIVE)")
            @RequestParam(required = false) PixKeyStatus status,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {

        // Garante que o tamanho máximo da página respeite o teto de 100 itens
        int cappedSize = Math.min(pageable.getPageSize(), 100);
        Pageable constrainedPageable = PageRequest.of(
                pageable.getPageNumber(),
                cappedSize,
                pageable.getSort()
        );

        return service.findAll(status, constrainedPageable);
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
}