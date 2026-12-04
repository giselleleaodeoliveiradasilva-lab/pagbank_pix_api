package br.com.pixkeys.exception;

/**
 * Erro de validação de um campo, devolvido na extensão {@code violations} do problema.
 * A mensagem descreve a regra e nunca repete o valor enviado.
 */
public record FieldViolation(String field, String message) {
}
