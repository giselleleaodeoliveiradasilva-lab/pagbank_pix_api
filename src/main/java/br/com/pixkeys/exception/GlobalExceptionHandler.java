package br.com.pixkeys.exception;

import br.com.pixkeys.exception.ApiError.FieldViolation;
import com.fasterxml.jackson.databind.exc.InvalidFormatException;
import com.fasterxml.jackson.databind.exc.UnrecognizedPropertyException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.data.mapping.PropertyReferenceException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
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

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Ponto único de tradução de exceções em respostas HTTP.
 * Estende ResponseEntityExceptionHandler para que as exceções do próprio Spring MVC
 * (404 de rota, 405, 415...) também saiam no formato {@link ApiError}.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * Em /by-key/{keyValue} a URI carrega CPF, e-mail ou telefone. Tudo depois de /by-key/ é mascarado
     * (inclusive rotas inexistentes abaixo dele), já que o path vai para o log e para o corpo do erro.
     */
    private static final Pattern KEY_VALUE_IN_PATH = Pattern.compile("(/by-key/).+");
    private static final String MASKED_KEY_VALUE = "$1***";

    // ===== Regras de negócio =====

    @ExceptionHandler(PixKeyNotFoundException.class)
    public ResponseEntity<Object> handleNotFound(PixKeyNotFoundException ex, WebRequest request) {
        return respond(HttpStatus.NOT_FOUND, ex.getMessage(), request, null);
    }

    @ExceptionHandler({DuplicatePixKeyException.class, PixKeyAlreadyInactiveException.class})
    public ResponseEntity<Object> handleConflict(BusinessException ex, WebRequest request) {
        return respond(HttpStatus.CONFLICT, ex.getMessage(), request, null);
    }

    /** Rede de segurança: uma nova BusinessException nunca vira 500 por esquecimento. */
    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<Object> handleBusiness(BusinessException ex, WebRequest request) {
        return respond(HttpStatus.UNPROCESSABLE_ENTITY, ex.getMessage(), request, null);
    }

    // ===== Concorrência e consulta =====

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Object> handleOptimisticLock(ObjectOptimisticLockingFailureException ex,
                                                       WebRequest request) {
        return respond(HttpStatus.CONFLICT,
                "A chave foi alterada por outra requisição. Tente novamente.", request, null);
    }

    @ExceptionHandler(PropertyReferenceException.class)
    public ResponseEntity<Object> handleInvalidSort(PropertyReferenceException ex, WebRequest request) {
        return respond(HttpStatus.BAD_REQUEST,
                "Parâmetro de ordenação inválido: '" + ex.getPropertyName() + "'", request, null);
    }

    // ===== Erro inesperado: nunca vaza detalhe interno =====

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Object> handleUnexpected(Exception ex, WebRequest request) {
        log.error("Unexpected error on {}", path(request), ex);
        return respond(HttpStatus.INTERNAL_SERVER_ERROR,
                "Erro interno inesperado. Tente novamente mais tarde.", request, null);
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

        return respond(HttpStatus.BAD_REQUEST, "Dados inválidos", request, violations);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(HttpMessageNotReadableException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        return respond(HttpStatus.BAD_REQUEST, unreadableMessage(ex), request, null);
    }

    /** Cobre UUID inválido no path e enum inválido em query param (ex.: ?status=XYZ). */
    @Override
    protected ResponseEntity<Object> handleTypeMismatch(TypeMismatchException ex,
                                                        HttpHeaders headers,
                                                        HttpStatusCode status,
                                                        WebRequest request) {
        String name = (ex instanceof MethodArgumentTypeMismatchException m) ? m.getName() : ex.getPropertyName();
        return respond(HttpStatus.BAD_REQUEST, "Valor inválido para o parâmetro '" + name + "'", request, null);
    }

    /** Todas as demais exceções do Spring MVC passam por aqui e saem como ApiError. */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex,
                                                             @Nullable Object body,
                                                             HttpHeaders headers,
                                                             HttpStatusCode statusCode,
                                                             WebRequest request) {
        HttpStatus status = HttpStatus.valueOf(statusCode.value());
        if (status.is5xxServerError()) {
            log.error("Server error on {}", path(request), ex);
        }
        ApiError error = ApiError.of(status, defaultMessage(status), path(request), null);
        return ResponseEntity.status(statusCode).headers(headers).body(error);
    }

    // ===== Helpers =====

    private ResponseEntity<Object> respond(HttpStatus status,
                                           String message,
                                           WebRequest request,
                                           @Nullable List<FieldViolation> violations) {
        if (status.is4xxClientError()) {
            log.warn("Request rejected: status={}, path={}, reason={}", status.value(), path(request), message);
        }
        return ResponseEntity.status(status).body(ApiError.of(status, message, path(request), violations));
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

    private static String defaultMessage(HttpStatus status) {
        return switch (status) {
            case NOT_FOUND -> "Recurso não encontrado";
            case METHOD_NOT_ALLOWED -> "Método HTTP não suportado para este recurso";
            case UNSUPPORTED_MEDIA_TYPE -> "Tipo de conteúdo não suportado: use application/json";
            case NOT_ACCEPTABLE -> "Formato de resposta não suportado";
            default -> status.is5xxServerError() ? "Erro interno inesperado" : "Requisição inválida";
        };
    }

    /** Único ponto de onde o handler lê o path: tanto o log quanto o ApiError recebem a versão mascarada. */
    private static String path(WebRequest request) {
        return (request instanceof ServletWebRequest servletRequest)
                ? KEY_VALUE_IN_PATH.matcher(servletRequest.getRequest().getRequestURI()).replaceFirst(MASKED_KEY_VALUE)
                : null;
    }
}