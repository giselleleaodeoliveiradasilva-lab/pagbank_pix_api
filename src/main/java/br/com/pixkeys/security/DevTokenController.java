package br.com.pixkeys.security;

import br.com.pixkeys.dto.request.DevTokenRequest;
import br.com.pixkeys.dto.response.DevTokenResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Só no perfil dev: gera um token para testar a API pelo Swagger ("Authorize") ou pelo curl. */
@RestController
@Profile("dev")
@Tag(name = "Token de desenvolvimento", description = "Só no perfil dev. Em produção os tokens vêm de um "
        + "provedor de identidade.")
public class DevTokenController {

    private final DevTokenService service;

    public DevTokenController(DevTokenService service) {
        this.service = service;
    }

    @PostMapping("/dev/token")
    @SecurityRequirements
    @Operation(summary = "Gera um token local",
            description = "Sem corpo, ou com a lista de escopos vazia, o token sai com todos os escopos. Copie o "
                    + "accessToken para o botão Authorize do Swagger.")
    @ApiResponse(responseCode = "200", description = "Token gerado")
    @ApiResponse(responseCode = "400", description = "Escopo desconhecido")
    public DevTokenResponse issue(@Valid @RequestBody(required = false) DevTokenRequest request) {
        List<String> scopes = (request == null) ? null : request.scopes();
        return service.issue(scopes);
    }
}
