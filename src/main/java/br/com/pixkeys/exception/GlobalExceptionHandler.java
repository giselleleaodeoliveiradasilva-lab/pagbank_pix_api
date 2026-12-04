package br.com.pixkeys.exception;

import br.com.pixkeys.observability.CorrelationIdFilter;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.TypeMismatchException;
import org.springframework.data.mapping.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.lang.Nullable;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Ponto único de tradução de exceções em respostas HTTP, no formato RFC 9457 (application/problem+json).
 * Estende ResponseEntityExceptionHandler para que as exceções do próprio Spring MVC
 * (404 de rota, 405, 415...) também saiam como {@link ProblemDetail}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Em /by-key/{keyValue} a URI carrega CPF, e-mail ou telefone. Tudo depois de /by-key/ é mascarado
     * (inclusive rotas inexistentes abaixo dele), já que o path vai para o log e para o campo instance.
     */
    private static final Pattern KEY_VALUE_IN_PATH = Pattern.compile("(/by-key/).+");
    private static final String MASKED_KEY_VALUE = "$1***";

    /** Usado só se o path mascarado não formar uma URI válida; nunca carrega o path original. */
    private static final URI UNKNOWN_INSTANCE = URI.create("/");

    // ===== Regras de negócio =====

    @ExceptionHandler(PixKeyNotFoundException.class)
    public ResponseEntity<Object> handleNotFound(PixKeyNotFoundException ex, WebRequest request) {
        return problem(HttpStatus.NOT_FOUND, ProblemType.PIX_KEY_NOT_FOUND, ex.getMessage(), request);
    }

    @ExceptionHandler(DuplicatePixKeyException.class)
    public ResponseEntity<Object> handleDuplicate(DuplicatePixKeyException ex, WebRequest request) {
        return problem(HttpStatus.CONFLICT, ProblemType.DUPLICATE_PIX_KEY, ex.getMessage(), request);
    }

    @ExceptionHandler(PixKeyAlreadyInactiveException.class)
    public ResponseEntity<Object> handleAlreadyInactive(PixKeyAlreadyInactiveException ex, WebRequest request) {
        return problem(HttpStatus.CONFLICT, ProblemType.PIX_KEY_ALREADY_INACTIVE, ex.getMessage(), request);
    }

    @ExceptionHandler(IdempotencyKeyInProgressException.class)
    public ResponseEntity<Object> handleIdempotencyInProgress(IdempotencyKeyInProgressException ex,
                                                              WebRequest request) {
        return problem(HttpStatus.CONFLICT, ProblemType.IDEMPOTENCY_KEY_IN_PROGRESS, ex.getMessage(), request);
    }

    /** 422, como recomenda o draft do IETF para Idempotency-Key reaproveitada com outro conteúdo. */
    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ResponseEntity<Object> handleIdempotencyReused(IdempotencyKeyReusedException ex, WebRequest request) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, ProblemType.IDEMPOTENCY_KEY_REUSED, ex.getMessage(), request);
    }

    /** Rede de segurança: uma nova BusinessException nunca vira 500 por esquecimento. */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Object> handleBusiness(BusinessException ex, WebRequest request) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, ProblemType.BUSINESS_RULE_VIOLATION, ex.getMessage(), request);
    }

    // ===== Concorrência e consulta =====

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Object> handleOptimisticLock(ObjectOptimisticLockingFailureException ex,
                                                       WebRequest request) {
        return problem(HttpStatus.CONFLICT, ProblemType.CONCURRENT_MODIFICATION,
                "A chave foi alterada por outra requisição. Tente novamente.", request);
    }

    @ExceptionHandler(PropertyReferenceException.class)
    public ResponseEntity<Object> handleInvalidSort(PropertyReferenceException ex, WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, ProblemType.INVALID_PARAMETER,
                "Parâmetro de ordenação inválido: '" + ex.getPropertyName() + "'", request);
    }

    // ===== Erro inesperado: nunca vaza detalhe interno =====

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        log.error("Unexpected error on {}", path(request), ex);
        return problem(HttpStatus.INTERNAL_SERVER_ERROR, ProblemType.INTERNAL_ERROR,
                "Erro interno inesperado. Tente novamente mais tarde.", request);
    }

    // ===== Exceções do Spring MVC =====

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        List<FieldViolation> violations = Stream.concat(
                        ex.getBindingResult().getFieldErrors().stream()
                                .map(e -> new FieldViolation(e.getField(), e.getDefaultMessage())),
                        ex.getBindingResult().getGlobalErrors().stream()
                                .map(e -> new FieldViolation(e.getObjectName(), e.getDefaultMessage())))
                .toList();

        return problem(HttpStatus.BAD_REQUEST, ProblemType.VALIDATION_ERROR,
                "Um ou mais campos são inválidos. Veja 'violations'.", request, violations, headers);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        return problem(HttpStatus.BAD_REQUEST, ProblemType.MALFORMED_REQUEST, unreadableMessage(ex), request,
                null, headers);
    }

    /** Cobre UUID inválido no path e enum inválido em query param (ex.: ?status=XYZ). */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex,
                                                        HttpHeaders headers,
                                                        HttpStatusCode status,
                                                        WebRequest request) {
        String name = (ex instanceof MethodArgumentTypeMismatchException m) ? m.getName() : ex.getPropertyName();
        return problem(HttpStatus.BAD_REQUEST, ProblemType.INVALID_PARAMETER,
                "Valor inválido para o parâmetro '" + name + "'", request, null, headers);
    }

    /**
     * Todas as demais exceções do Spring MVC passam por aqui. O corpo que o Spring monta é descartado:
     * o detail dele pode repetir a URI (ex.: "No static resource .../by-key/{cpf}").
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex,
                                                             @Nullable Object body,
                                                             HttpHeaders headers,
                                                             HttpStatusCode statusCode,
                                                             WebRequest request) {
        if (statusCode.is5xxServerError()) {
            log.error("Server error on {}", path(request), ex);
        }
        ProblemType type = typeFor(statusCode);
        return problem(statusCode, type, defaultDetail(type), request, null, headers);
    }

    // ===== Montagem do problema =====

    private ResponseEntity<Object> problem(HttpStatusCode status, ProblemType type, String detail,
                                           WebRequest request) {
        return problem(status, type, detail, request, null, HttpHeaders.EMPTY);
    }

    private ResponseEntity<Object> problem(HttpStatusCode status,
                                           ProblemType type,
                                           String detail,
                                           WebRequest request,
                                           @Nullable List<FieldViolation> violations,
                                           HttpHeaders headers) {
        String path = path(request);
        if (status.is4xxClientError()) {
            log.warn("Request rejected: status={}, type={}, path={}, reason={}",
                    status.value(), type, path, detail);
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(type.uri());
        problem.setTitle(type.title());
        // Sempre preenchido: se ficasse nulo, o Spring MVC o completaria com a URI original, sem a máscara.
        problem.setInstance(instance(path));
        problem.setProperty("timestamp", Instant.now());
        String correlationId = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (correlationId != null) {
            problem.setProperty("correlationId", correlationId);
        }
        if (violations != null) {
            problem.setProperty("violations", violations);
        }

        return ResponseEntity.status(status)
                .headers(headers)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    private static ProblemType typeFor(HttpStatusCode status) {
        return switch (status.value()) {
            case 404 -> ProblemType.RESOURCE_NOT_FOUND;
            case 405 -> ProblemType.METHOD_NOT_ALLOWED;
            case 406 -> ProblemType.NOT_ACCEPTABLE;
            case 415 -> ProblemType.UNSUPPORTED_MEDIA_TYPE;
            default -> status.is5xxServerError() ? ProblemType.INTERNAL_ERROR : ProblemType.INVALID_REQUEST;
        };
    }

    private static String defaultDetail(ProblemType type) {
        return switch (type) {
            case RESOURCE_NOT_FOUND -> "O caminho informado não corresponde a nenhum recurso da API";
            case METHOD_NOT_ALLOWED -> "Método HTTP não suportado para este recurso";
            case NOT_ACCEPTABLE -> "Formato de resposta não suportado: aceite application/json";
            case UNSUPPORTED_MEDIA_TYPE -> "Tipo de conteúdo não suportado: use application/json";
            case INTERNAL_ERROR -> "Erro interno inesperado. Tente novamente mais tarde.";
            default -> "Requisição inválida";
        };
    }

    private static String unreadableMessage(HttpMessageNotReadableException ex) {
        Throwable cause = ex.getCause();
        if (cause instanceof InvalidFormatException ife
                && ife.getTargetType() != null && ife.getTargetType().isEnum()) {
            String field = ife.getPath().isEmpty() ? "campo"
                    : ife.getPath().get(ife.getPath().size() - 1).getFieldName();
            return "Valor inválido para '" + field + "'. Valores aceitos: "
                    + Arrays.toString(ife.getTargetType().getEnumConstants());
        }
        if (cause instanceof UnrecognizedPropertyException upe) {
            return "Campo desconhecido: '" + upe.getPropertyName() + "'";
        }
        return "Corpo da requisição ausente ou malformado";
    }

    /** Único ponto de onde o handler lê o path: tanto o log quanto o instance recebem a versão mascarada. */
    @Nullable
    private static String path(WebRequest request) {
        return (request instanceof ServletWebRequest servletRequest)
                ? KEY_VALUE_IN_PATH.matcher(servletRequest.getRequest().getRequestURI()).replaceFirst(MASKED_KEY_VALUE)
                : null;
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
