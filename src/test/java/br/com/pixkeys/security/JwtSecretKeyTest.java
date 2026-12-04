package br.com.pixkeys.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecretKeyTest {

    @Test
    @DisplayName("aceita chave com 32 bytes ou mais, como HmacSHA256")
    void acceptsLongEnoughKey() {
        assertThat(JwtSecretKey.from("a".repeat(JwtSecretKey.MIN_BYTES)).getAlgorithm()).isEqualTo("HmacSHA256");
    }

    @Test
    @DisplayName("recusa chave curta ou ausente, sem repetir a chave na mensagem")
    void rejectsShortKey() {
        String shortSecret = "s".repeat(JwtSecretKey.MIN_BYTES - 1);

        assertThatThrownBy(() -> JwtSecretKey.from(shortSecret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("32 bytes")
                .hasMessageNotContaining(shortSecret);
        assertThatThrownBy(() -> JwtSecretKey.from(null)).isInstanceOf(IllegalStateException.class);
    }
}
