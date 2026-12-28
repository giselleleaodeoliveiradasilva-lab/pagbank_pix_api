package br.com.pixkeys.security;

import br.com.pixkeys.observability.CorrelationIdFilter;
import br.com.pixkeys.service.AuditContext;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Autor vindo do {@code sub} do JWT validado e correlation id vindo do MDC ({@link CorrelationIdFilter}). */
@Component
public class JwtAuditContext implements AuditContext {

    @Override
    public String actorSubject() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            String subject = jwt.getToken().getSubject();
            if (subject != null && !subject.isBlank()) {
                return subject;
            }
        }
        throw new IllegalStateException("No authenticated JWT subject available for the audit trail");
    }

    @Override
    public UUID correlationId() {
        String value = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (value == null) {
            return null;
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ex) {
            // O filtro só põe UUID no MDC; um valor estranho perde a correlação, mas não derruba a operação.
            return null;
        }
    }
}
