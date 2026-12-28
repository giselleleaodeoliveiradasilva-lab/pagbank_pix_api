package br.com.pixkeys.service;

import java.util.UUID;

/**
 * Quem está agindo e em qual requisição. Fica no service como interface para a regra de auditoria não depender do
 * Spring Security nem do MDC; a implementação mora em {@code security}.
 */
public interface AuditContext {

    /**
     * O {@code sub} do token da requisição.
     *
     * @throws IllegalStateException se não há um usuário autenticado: sem autor, o evento não é gravado e a operação
     *                               inteira é desfeita
     */
    String actorSubject();

    /** O correlation id da requisição, ou {@code null} fora de uma requisição HTTP. */
    UUID correlationId();
}
