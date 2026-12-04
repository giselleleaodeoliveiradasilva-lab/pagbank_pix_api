package br.com.pixkeys.entity;

import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PixKeyTest {

    @Test
    @DisplayName("create: toda chave nasce ATIVA e sem data de inativação")
    void createStartsActive() {
        PixKey key = PixKey.create(PixKeyType.CPF, VALID_CPF);

        assertThat(key.getKeyType()).isEqualTo(PixKeyType.CPF);
        assertThat(key.getKeyValue()).isEqualTo(VALID_CPF);
        assertThat(key.getStatus()).isEqualTo(PixKeyStatus.ACTIVE);
        assertThat(key.isActive()).isTrue();
        assertThat(key.getInactivatedAt()).isNull();
    }

    @Test
    @DisplayName("create: rejeita tipo ou valor nulos")
    void createRejectsNulls() {
        assertThatThrownBy(() -> PixKey.create(null, VALID_CPF)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> PixKey.create(PixKeyType.CPF, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("inactivate: muda status e registra o instante")
    void inactivateChangesStateAndStampsTime() {
        PixKey key = PixKey.create(PixKeyType.EMAIL, "ana@exemplo.com");

        key.inactivate();

        assertThat(key.getStatus()).isEqualTo(PixKeyStatus.INACTIVE);
        assertThat(key.isActive()).isFalse();
        assertThat(key.getInactivatedAt()).isNotNull();
    }

    @Test
    @DisplayName("inactivate: protege a invariante quando já está inativa")
    void inactivateTwiceThrows() {
        PixKey key = PixKey.create(PixKeyType.EMAIL, "ana@exemplo.com");
        key.inactivate();

        assertThatThrownBy(key::inactivate).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("toString: nunca expõe o valor da chave (dado pessoal)")
    void toStringDoesNotLeakKeyValue() {
        PixKey key = PixKey.create(PixKeyType.CPF, VALID_CPF);

        assertThat(key.toString()).doesNotContain(VALID_CPF);
    }

    @Test
    @DisplayName("datas em microssegundos, a precisão do banco: a resposta do cadastro bate com as leituras seguintes")
    void timestampsHaveDatabasePrecision() {
        PixKey key = PixKey.create(PixKeyType.CPF, VALID_CPF);
        key.onCreate();
        key.inactivate();

        assertThat(key.getCreatedAt().getNano() % 1_000).isZero();
        assertThat(key.getInactivatedAt().getNano() % 1_000).isZero();
    }}
