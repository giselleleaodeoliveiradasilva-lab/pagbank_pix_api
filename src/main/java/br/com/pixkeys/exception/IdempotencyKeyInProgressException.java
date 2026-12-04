package br.com.pixkeys.exception;

/** Outra requisição com a mesma Idempotency-Key está sendo processada neste momento. */
public class IdempotencyKeyInProgressException extends BusinessException {

    public IdempotencyKeyInProgressException() {
        super("Outra requisição com esta Idempotency-Key está em processamento. Tente novamente em instantes.");
    }
}
