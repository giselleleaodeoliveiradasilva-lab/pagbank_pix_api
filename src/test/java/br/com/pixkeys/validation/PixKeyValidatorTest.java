package br.com.pixkeys.validation;

import br.com.pixkeys.dto.request.CreatePixKeyRequest;
import br.com.pixkeys.enums.PixKeyType;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Testa as regras reais de Bean Validation (sem mocks e sem subir o Spring).
 */
class PixKeyValidatorTest {

    private static ValidatorFactory factory;
    private static Validator validator;

    @BeforeAll
    static void setUp() {
        factory = Validation.buildDefaultValidatorFactory();
        validator = factory.getValidator();
    }

    @AfterAll
    static void tearDown() {
        factory.close();
    }

    private static Set<ConstraintViolation<CreatePixKeyRequest>> validate(PixKeyType type, String value) {
        return validator.validate(new CreatePixKeyRequest(type, value));
    }

    private static void assertSingleViolationOnKeyValue(Set<ConstraintViolation<CreatePixKeyRequest>> violations,
                                                        String expectedMessagePart) {
        assertThat(violations).singleElement().satisfies(v -> {
            assertThat(v.getPropertyPath().toString()).isEqualTo("keyValue");
            assertThat(v.getMessage()).contains(expectedMessagePart);
        });
    }

    @Nested
    @DisplayName("CPF")
    class Cpf {

        @Test
        void validCpfPasses() {
            assertThat(validate(PixKeyType.CPF, VALID_CPF)).isEmpty();
        }

        @Test
        @DisplayName("espaços nas pontas são ignorados: valida o valor já normalizado")
        void trimsSurroundingSpaces() {
            assertThat(validate(PixKeyType.CPF, "  " + VALID_CPF + "  ")).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {"52998224726", "11111111111", "529.982.247-25"})
        void invalidCpfFails(String value) {
            assertSingleViolationOnKeyValue(validate(PixKeyType.CPF, value), "CPF inválido");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"   ", "\t"})
        @DisplayName("ausente, vazio ou só espaços: é obrigatório (e não 'CPF inválido')")
        void missingValueFails(String value) {
            assertSingleViolationOnKeyValue(validate(PixKeyType.CPF, value), "obrigatório");
        }
    }

    @Nested
    @DisplayName("E-mail")
    class Email {

        @ParameterizedTest
        @ValueSource(strings = {"ana@exemplo.com", "ana.silva+pix@exemplo.com.br", "A_B-c@sub.dominio.org"})
        void validEmailPasses(String value) {
            assertThat(validate(PixKeyType.EMAIL, value)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {"ana@", "@exemplo.com", "ana@exemplo", "ana silva@exemplo.com", "ana.exemplo.com"})
        void invalidEmailFails(String value) {
            assertSingleViolationOnKeyValue(validate(PixKeyType.EMAIL, value), "E-mail inválido");
        }

        private static String emailWithLength(int length) {
            String domain = "@x.com";
            return "a".repeat(length - domain.length()) + domain;
        }

        @ParameterizedTest(name = "{0} caracteres passa")
        @DisplayName("limite de 77 caracteres: 76 e 77 passam")
        @ValueSource(ints = {76, 77})
        void lengthUpTo77Passes(int length) {
            String email = emailWithLength(length);

            assertThat(email).hasSize(length);
            assertThat(validate(PixKeyType.EMAIL, email)).isEmpty();
        }

        @Test
        @DisplayName("limite de 77 caracteres: 78 falha")
        void length78Fails() {
            String email = emailWithLength(78);

            assertThat(email).hasSize(78);
            assertSingleViolationOnKeyValue(validate(PixKeyType.EMAIL, email), "E-mail inválido");
        }

        @Test
        @DisplayName("o limite vale depois da normalização: espaços nas pontas não contam")
        void lengthIsCheckedAfterTrim() {
            assertThat(validate(PixKeyType.EMAIL, "  " + emailWithLength(77).toUpperCase() + "  ")).isEmpty();
            assertSingleViolationOnKeyValue(
                    validate(PixKeyType.EMAIL, "  " + emailWithLength(78) + "  "), "E-mail inválido");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void missingValueFails(String value) {
            assertSingleViolationOnKeyValue(validate(PixKeyType.EMAIL, value), "obrigatório");
        }
    }

    @Nested
    @DisplayName("Telefone")
    class Phone {

        @ParameterizedTest
        @ValueSource(strings = {"+5521987654321", "  +5511912345678 "})
        void validPhonePasses(String value) {
            assertThat(validate(PixKeyType.PHONE, value)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "5521987654321",    // sem o +
                "+552133334444",    // telefone fixo (8 dígitos): PIX aceita só celular
                "+5521887654321",   // celular não começa com 9
                "+5502987654321",   // DDD com zero
                "+552198765432",    // dígito faltando
                "+55219876543210",  // dígito sobrando
                "(21) 98765-4321"
        })
        void invalidPhoneFails(String value) {
            assertSingleViolationOnKeyValue(validate(PixKeyType.PHONE, value), "Telefone inválido");
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void missingValueFails(String value) {
            assertSingleViolationOnKeyValue(validate(PixKeyType.PHONE, value), "obrigatório");
        }
    }

    @Nested
    @DisplayName("Chave aleatória")
    class Random {

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = "   ")
        void omittedValuePasses(String value) {
            assertThat(validate(PixKeyType.RANDOM, value)).isEmpty();
        }

        @ParameterizedTest
        @ValueSource(strings = {"3f6c1c1e-6a52-4f0b-9e57-0d3b5d6f2a11", "  qualquer-valor  "})
        void clientProvidedValueFails(String value) {
            assertSingleViolationOnKeyValue(validate(PixKeyType.RANDOM, value), "gerada pelo servidor");
        }
    }

    @Test
    @DisplayName("tipo ausente: só o @NotNull reclama, o validador de classe não duplica o erro")
    void missingTypeReportsOnlyNotNull() {
        Set<ConstraintViolation<CreatePixKeyRequest>> violations = validate(null, VALID_CPF);

        assertThat(violations).singleElement().satisfies(v -> {
            assertThat(v.getPropertyPath().toString()).isEqualTo("keyType");
            assertThat(v.getMessage()).contains("obrigatório");
        });
    }
}
