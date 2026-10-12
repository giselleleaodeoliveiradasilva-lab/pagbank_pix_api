package br.com.pixkeys.exception;

import java.util.UUID;

public class PixKeyAlreadyInactiveException extends BusinessException {

    public PixKeyAlreadyInactiveException(UUID id) {
        super("A chave PIX já está inativa: " + id);
    }
}