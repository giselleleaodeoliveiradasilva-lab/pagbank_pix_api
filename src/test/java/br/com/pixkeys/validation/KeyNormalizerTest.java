package br.com.pixkeys.validation;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

class KeyNormalizerTest {

    @ParameterizedTest(name = "\"{0}\" -> \"{1}\"")
    @DisplayName("remove espaços nas pontas e converte o e-mail para minúsculas")
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
            "Ana@Exemplo.COM          | ana@exemplo.com",
            "\"  ana@exemplo.com  \"  | ana@exemplo.com",
            "\"\t52998224725 \"       | 52998224725"
    })
    void trimsAndLowercases(String input, String expected) {
        assertThat(KeyNormalizer.normalize(input)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} não muda")
    @DisplayName("CPF, telefone e UUID já normalizados não são alterados")
    @CsvSource({
            "52998224725",
            "+5521987654321",
            "3f6c1c1e-6a52-4f0b-9e57-0d3b5d6f2a11"
    })
    void keepsCaseFreeValuesUnchanged(String value) {
        assertThat(KeyNormalizer.normalize(value)).isEqualTo(value);
    }

    @Test
    @DisplayName("é idempotente: normalizar duas vezes dá o mesmo resultado")
    void isIdempotent() {
        String once = KeyNormalizer.normalize("  Ana@Exemplo.COM ");

        assertThat(KeyNormalizer.normalize(once)).isEqualTo(once);
    }

    @Test
    @DisplayName("não depende do idioma da JVM: em turco, 'I' não vira 'ı' (i sem ponto)")
    void isLocaleIndependent() {
        Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));

            assertThat(KeyNormalizer.normalize("ANA.LIMA@EXEMPLO.COM")).isEqualTo("ana.lima@exemplo.com");
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("null continua null e só espaços vira vazio")
    void handlesNullAndBlank() {
        assertThat(KeyNormalizer.normalize(null)).isNull();
        assertThat(KeyNormalizer.normalize("   ")).isEmpty();
    }
}
