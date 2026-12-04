package br.com.pixkeys.service;

import br.com.pixkeys.dto.response.PixKeyResponse;

/**
 * Resultado do cadastro.
 *
 * @param key      a chave cadastrada
 * @param replayed {@code true} quando a Idempotency-Key já tinha sido usada para este mesmo pedido e nada foi
 *                 criado agora: a resposta repete o cadastro original
 */
public record CreatePixKeyResult(PixKeyResponse key, boolean replayed) {
}
