package br.com.pixkeys.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Pattern;

import java.util.List;

/**
 * Pedido de token local (perfil dev).
 *
 * @param scopes escopos do token; vazio ou ausente gera um token com todos
 */
public record DevTokenRequest(
        @Schema(example = "[\"pix-keys:read\", \"pix-keys:write\"]")
        List<@Pattern(regexp = "pix-keys:read|pix-keys:write|metrics:read|pix-keys:audit",
                message = "Escopo desconhecido. Use pix-keys:read, pix-keys:write, metrics:read ou pix-keys:audit")
                String> scopes) {
}
