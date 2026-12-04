package br.com.pixkeys.security;

import br.com.pixkeys.exception.ProblemDetails;
import br.com.pixkeys.exception.ProblemType;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.server.resource.web.BearerTokenAuthenticationEntryPoint;
import org.springframework.security.oauth2.server.resource.web.access.BearerTokenAccessDeniedHandler;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 401 e 403 no mesmo formato RFC 9457 do resto da API. Os erros de segurança acontecem nos filtros, antes do
 * Spring MVC, então não passam pelo GlobalExceptionHandler.
 * <p>
 * O header WWW-Authenticate continua vindo das implementações padrão do resource server. O detail é fixo: não
 * repete o motivo da recusa do token, nem o token, nem o path sem máscara.
 */
@Component
public class ProblemSecurityHandler implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final Logger log = LoggerFactory.getLogger(ProblemSecurityHandler.class);

    private final AuthenticationEntryPoint bearerEntryPoint = new BearerTokenAuthenticationEntryPoint();
    private final AccessDeniedHandler bearerAccessDenied = new BearerTokenAccessDeniedHandler();
    private final ObjectMapper objectMapper;

    public ProblemSecurityHandler(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException ex) throws IOException, ServletException {
        bearerEntryPoint.commence(request, response, ex);
        write(request, response, HttpStatus.UNAUTHORIZED, ProblemType.UNAUTHORIZED,
                "Envie um token válido no header Authorization: Bearer <token>");
    }

    @Override
    public void handle(HttpServletRequest request, HttpServletResponse response,
                       AccessDeniedException ex) throws IOException, ServletException {
        bearerAccessDenied.handle(request, response, ex);
        write(request, response, HttpStatus.FORBIDDEN, ProblemType.FORBIDDEN,
                "O token não tem o escopo necessário para esta operação");
    }

    private void write(HttpServletRequest request, HttpServletResponse response, HttpStatus status,
                       ProblemType type, String detail) throws IOException {
        String path = ProblemDetails.maskPath(request.getRequestURI());
        log.warn("Request rejected: status={}, type={}, path={}, reason={}", status.value(), type, path, detail);

        ProblemDetail problem = ProblemDetails.create(status, type, detail, path);
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
