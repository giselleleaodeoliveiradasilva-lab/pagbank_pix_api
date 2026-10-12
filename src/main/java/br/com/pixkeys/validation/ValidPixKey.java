package br.com.pixkeys.validation;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Valida a consistência entre {@code keyType} e {@code keyValue}.
 */
@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = PixKeyValidator.class)
public @interface ValidPixKey {

    String message() default "Chave PIX inválida";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};
}
