package br.com.pixkeys.exception;

import java.util.UUID;

public class PixKeyNotFoundException extends BusinessException {

    private PixKeyNotFoundException(String message) {
        super(message);
    }

    public static PixKeyNotFoundException byId(UUID id) {
        return new PixKeyNotFoundException("Chave PIX não encontrada para o id: " + id);
    }

    /** A mensagem não inclui o valor da chave, pois pode ser dado pessoal. */
    public static PixKeyNotFoundException byKeyValue() {
        return new PixKeyNotFoundException("Chave PIX não encontrada para o valor informado");
    }
}
