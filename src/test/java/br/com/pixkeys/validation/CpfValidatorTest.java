package br.com.pixkeys.validation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class CpfValidatorTest {

    @ParameterizedTest(name = "CPF {0} é válido")
    @DisplayName("aceita CPFs com dígitos verificadores corretos")
    @ValueSource(strings = {
            "52998224725",
            "11144477735",
            "00000000191",
            "00000000604"   // resto 10 no primeiro dígito: exercita a regra "10 vira 0"
    })
    void acceptsValidCpfs(String cpf) {
        assertThat(CpfValidator.isValid(cpf)).isTrue();
    }

    @ParameterizedTest(name = "CPF {0} é inválido")
    @DisplayName("rejeita CPFs inconsistentes")
    @NullAndEmptySource
    @ValueSource(strings = {
            "52998224735",      // 1º dígito verificador errado
            "52998224726",      // 2º dígito verificador errado
            "11111111111",      // dígitos repetidos
            "00000000000",
            "529.982.247-25",   // pontuação não é aceita
            "5299822472",       // 10 dígitos
            "529982247250",     // 12 dígitos
            "abcdefghijk",
            "5299822472a",
            "         "
    })
    void rejectsInvalidCpfs(String cpf) {
        assertThat(CpfValidator.isValid(cpf)).isFalse();
    }
}