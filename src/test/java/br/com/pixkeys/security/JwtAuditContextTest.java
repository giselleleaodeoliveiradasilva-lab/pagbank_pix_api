package br.com.pixkeys.security;

import br.com.pixkeys.observability.CorrelationIdFilter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

class JwtAuditContextTest {

    private final JwtAuditContext context = new JwtAuditContext();

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        MDC.clear();
    }

    private static void authenticateWith(Jwt.Builder jwt) {
        SecurityContextHolder.getContext().setAuthentication(
                new JwtAuthenticationToken(jwt.header("alg", "HS256").claim("scope", "pix-keys:write").build()));
    }

    @Test
    @DisplayName("o autor é o sub do JWT autenticado")
    void actorIsJwtSubject() {
        authenticateWith(Jwt.withTokenValue("token").subject("operator-42"));

        assertThat(context.actorSubject()).isEqualTo("operator-42");
    }

    @Test
    @DisplayName("sem autenticação, com outro tipo de autenticação ou com sub em branco: IllegalStateException")
    void missingSubjectFails() {
        assertThatIllegalStateException().isThrownBy(context::actorSubject);

        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken("user", "pwd"));
        assertThatIllegalStateException().isThrownBy(context::actorSubject);

        authenticateWith(Jwt.withTokenValue("token").subject(" "));
        assertThatIllegalStateException().isThrownBy(context::actorSubject);
    }

    @Test
    @DisplayName("o correlation id vem do MDC; ausente ou fora do formato UUID vira nulo")
    void correlationIdFromMdc() {
        assertThat(context.correlationId()).isNull();

        UUID id = UUID.randomUUID();
        MDC.put(CorrelationIdFilter.MDC_KEY, id.toString());
        assertThat(context.correlationId()).isEqualTo(id);

        MDC.put(CorrelationIdFilter.MDC_KEY, "nao-e-uuid");
        assertThat(context.correlationId()).isNull();
    }
}
