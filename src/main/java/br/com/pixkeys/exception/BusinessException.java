package br.com.pixkeys.exception;

/**
 * Base das exceções de regra de negócio.
 * O @RestControllerAdvice (Agente QA) traduz cada subclasse para o HTTP status adequado.
 */
public abstract class BusinessException extends RuntimeException {

    protected BusinessException(String message) {
        super(message);
    }
}