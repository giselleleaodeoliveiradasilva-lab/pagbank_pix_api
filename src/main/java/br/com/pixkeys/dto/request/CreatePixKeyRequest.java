package br.com.pixkeys.dto.request;

import br.com.pixkeys.enums.PixKeyType;
import br.com.pixkeys.validation.ValidPixKey;
import jakarta.validation.constraints.NotNull;

/**
 * Payload de criação de chave PIX.
 * Para RANDOM, {@code keyValue} deve ser omitido: o servidor gera o UUID.
 */
@ValidPixKey
public record CreatePixKeyRequest(

        @NotNull(message = "O tipo da chave é obrigatório")
        PixKeyType keyType,

        String keyValue
) {

    /** Normalização mínima: remove espaços nas pontas. */
    public CreatePixKeyRequest {
        keyValue = keyValue == null ? null : keyValue.trim();
    }
}
