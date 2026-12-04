package br.com.pixkeys.exception;

/** A Idempotency-Key já foi usada para criar uma chave diferente da pedida agora. */
public class IdempotencyKeyReusedException extends BusinessException {

    public IdempotencyKeyReusedException() {
        super("Esta Idempotency-Key já foi usada com um conteúdo diferente. "
                + "Gere uma nova chave para um novo cadastro.");
    }
}
