package br.com.pixkeys.exception;

import br.com.pixkeys.observability.CorrelationIdFilter;
import org.slf4j.MDC;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.lang.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.regex.Pattern;

/**
 * Monta os {@link ProblemDetail} da API e mascara o path. Usado pelo {@link GlobalExceptionHandler} e pelos erros
 * 401/403 do Spring Security, que acontecem nos filtros, antes do Spring MVC: os dois saem no mesmo formato e
 * com a mesma máscara.
 */
public final class ProblemDetails {

    /**
     * Em /by-key/{keyValue} a URI carrega CPF, e-mail ou telefone. Tudo depois de /by-key/ é mascarado
     * (inclusive rotas inexistentes abaixo dele), já que o path vai para o log e para o campo instance.
     */
    private static final Pattern KEY_VALUE_IN_PATH = Pattern.compile("(/by-key/).+");
    private static final String MASKED_KEY_VALUE = "$1***";

    /** Usado só se o path mascarado não formar uma URI válida; nunca carrega o path original. */
    private static final URI UNKNOWN_INSTANCE = URI.create("/");

    private ProblemDetails() {
    }

    public static String maskPath(String requestUri) {
        return KEY_VALUE_IN_PATH.matcher(requestUri).replaceFirst(MASKED_KEY_VALUE);
    }

    /**
     * @param maskedPath já passado por {@link #maskPath}; vira o {@code instance}, que é sempre preenchido: se
     *                   ficasse nulo, o Spring MVC o completaria com a URI original, sem a máscara
     */
    public static ProblemDetail create(HttpStatusCode status, ProblemType type, String detail,
                                       @Nullable String maskedPath) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(type.uri());
        problem.setTitle(type.title());
        problem.setInstance(instance(maskedPath));
        problem.setProperty("timestamp", Instant.now());
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        }
        return problem;
    }

    private static URI instance(@Nullable String maskedPath) {
        if (maskedPath == null) {
            return UNKNOWN_INSTANCE;
        }
        try {
            return new URI(maskedPath);
        } catch (URISyntaxException ex) {
            return UNKNOWN_INSTANCE;
        }
    }
}
