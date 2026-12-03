package br.com.pixkeys.validation;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;

import java.util.function.Predicate;
import java.util.regex.Pattern;

public class PixKeyValidator implements ConstraintValidator<ValidPixKey, CreatePixKeyRequest> {

    private static final int EMAIL_MAX_LENGTH = 77;
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
    /** Formato PIX: +55 + DDD (2 dígitos) + celular iniciado em 9 (9 dígitos). */
    private static final Pattern PHONE_PATTERN = Pattern.compile("^\\+55[1-9]{2}9\\d{8}$");

    @Override
    public boolean isValid(CreatePixKeyRequest request, ConstraintValidatorContext context) {
        // Nulos são responsabilidade do @NotNull; aqui validamos apenas a coerência.
        if (request == null || request.keyType() == null) {
            return true;
        }

        return switch (request.keyType()) {
            case RANDOM -> validateRandom(request, context);
            case CPF -> validateValue(request, context, CpfValidator::isValid,
                    "CPF inválido: informe 11 dígitos numéricos válidos");
            case EMAIL -> validateValue(request, context, PixKeyValidator::isValidEmail,
                    "E-mail inválido ou maior que " + EMAIL_MAX_LENGTH + " caracteres");
            case PHONE -> validateValue(request, context, PixKeyValidator::isValidPhone,
                    "Telefone inválido: use o formato +55DDNNNNNNNNN (ex.: +5521987654321)");
        };
    }

    private boolean validateRandom(CreatePixKeyRequest request, ConstraintValidatorContext context) {
        String value = KeyNormalizer.normalize(request.keyValue());
        if (value != null && !value.isEmpty()) {
            return reject(context, "Chave aleatória é gerada pelo servidor: não informe o valor");
        }
        return true;
    }

    private boolean validateValue(CreatePixKeyRequest request,
                                  ConstraintValidatorContext context,
                                  Predicate<String> formatRule,
                                  String invalidFormatMessage) {
        // Valida o mesmo valor que será gravado: ex. o limite de 77 caracteres vale depois do trim.
        String value = KeyNormalizer.normalize(request.keyValue());
        if (value == null || value.isEmpty()) {
            return reject(context, "O valor da chave é obrigatório para o tipo " + request.keyType());
        }
        if (!formatRule.test(value)) {
            return reject(context, invalidFormatMessage);
        }
        return true;
    }

    private static boolean isValidEmail(String value) {
        return value.length() <= EMAIL_MAX_LENGTH && EMAIL_PATTERN.matcher(value).matches();
    }

    private static boolean isValidPhone(String value) {
        return PHONE_PATTERN.matcher(value).matches();
    }

    /** Associa o erro ao campo {@code keyValue} em vez do objeto inteiro. */
    private boolean reject(ConstraintValidatorContext context, String message) {
        context.disableDefaultConstraintViolation();
        context.buildConstraintViolationWithTemplate(message)
                .addPropertyNode("keyValue")
                .addConstraintViolation();
        return false;
    }
}