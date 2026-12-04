package br.com.pixkeys.dto.response;

/**
 * Token local emitido no perfil dev.
 *
 * @param accessToken      o JWT, para o header {@code Authorization: Bearer <accessToken>}
 * @param tokenType        sempre {@code Bearer}
 * @param expiresInSeconds validade do token
 * @param scope            escopos do token, separados por espaço
 */
public record DevTokenResponse(String accessToken, String tokenType, long expiresInSeconds, String scope) {
}
