package br.com.pixkeys.exception;

import java.net.URI;

/**
 * Tipos de problema (RFC 9457) que a API devolve no campo {@code type}.
 * O cliente deve se guiar pelo {@code type}, e não pelo texto: o {@code title} é fixo por tipo e o
 * {@code detail} pode variar. Cada URI abre a seção correspondente em docs/problems.md.
 */
public enum ProblemType {

    VALIDATION_ERROR("validation-error", "Dados inválidos"),
    MALFORMED_REQUEST("malformed-request", "Requisição malformada"),
    INVALID_PARAMETER("invalid-parameter", "Parâmetro inválido"),
    UNAUTHORIZED("unauthorized", "Não autenticado"),
    FORBIDDEN("forbidden", "Acesso negado"),
    PIX_KEY_NOT_FOUND("pix-key-not-found", "Chave PIX não encontrada"),
    RESOURCE_NOT_FOUND("resource-not-found", "Recurso não encontrado"),
    METHOD_NOT_ALLOWED("method-not-allowed", "Método não suportado"),
    NOT_ACCEPTABLE("not-acceptable", "Formato de resposta não suportado"),
    UNSUPPORTED_MEDIA_TYPE("unsupported-media-type", "Tipo de conteúdo não suportado"),
    DUPLICATE_PIX_KEY("duplicate-pix-key", "Chave PIX já cadastrada"),
    PIX_KEY_ALREADY_INACTIVE("pix-key-already-inactive", "Chave PIX já inativa"),
    CONCURRENT_MODIFICATION("concurrent-modification", "Conflito de concorrência"),
    IDEMPOTENCY_KEY_IN_PROGRESS("idempotency-key-in-progress", "Idempotency-Key em processamento"),
    IDEMPOTENCY_KEY_REUSED("idempotency-key-reused", "Idempotency-Key reutilizada"),
    BUSINESS_RULE_VIOLATION("business-rule-violation", "Regra de negócio violada"),
    INVALID_REQUEST("invalid-request", "Requisição inválida"),
    INTERNAL_ERROR("internal-error", "Erro interno");

    static final String BASE_URI =
            "https://github.com/giselleleaodeoliveiradasilva-lab/pagbank_pix_api/blob/main/docs/problems.md#";

    private final URI uri;
    private final String title;

    ProblemType(String slug, String title) {
        this.uri = URI.create(BASE_URI + slug);
        this.title = title;
    }

    public URI uri() {
        return uri;
    }

    public String title() {
        return title;
    }
}
