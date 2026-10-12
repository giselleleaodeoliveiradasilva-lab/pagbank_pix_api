package br.com.pixkeys.exception;

import org.springframework.http.HttpStatus;

import java.time.Instant;
import java.util.List;

/**
 * Contrato único de erro da API. Campos nulos (ex.: violations) são omitidos no JSON.
 */
public record ApiError(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,
        List<FieldViolation> violations
) {

    public record FieldViolation(String field, String message) {
    }

    public static ApiError of(HttpStatus status, String message, String path, List<FieldViolation> violations) {
        return new ApiError(Instant.now(), status.value(), status.getReasonPhrase(), message, path, violations);
    }
}