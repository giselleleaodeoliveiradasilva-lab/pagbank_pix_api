package br.com.pixkeys.exception;

public class DuplicatePixKeyException extends BusinessException {

    public DuplicatePixKeyException() {
        super("Já existe uma chave PIX cadastrada com este valor");
    }
}