package br.com.pixkeys.mapper;

import br.com.pixkeys.dto.response.PixKeyResponse;
import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyStatus;
import br.com.pixkeys.enums.PixKeyType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static br.com.pixkeys.support.PixKeyTestFactory.VALID_CPF;
import static br.com.pixkeys.support.PixKeyTestFactory.persistedKey;
import static org.assertj.core.api.Assertions.assertThat;

class PixKeyMapperTest {

    private final PixKeyMapper mapper = new PixKeyMapper();

    @Test
    @DisplayName("mapeia todos os campos de uma chave ativa")
    void mapsActiveKey() {
        PixKey key = persistedKey(PixKeyType.CPF, VALID_CPF);

        PixKeyResponse response = mapper.toResponse(key);

        assertThat(response.id()).isEqualTo(key.getId());
        assertThat(response.keyType()).isEqualTo(PixKeyType.CPF);
        assertThat(response.keyValue()).isEqualTo(VALID_CPF);
        assertThat(response.status()).isEqualTo(PixKeyStatus.ACTIVE);
        assertThat(response.createdAt()).isEqualTo(key.getCreatedAt());
        assertThat(response.inactivatedAt()).isNull();
    }

    @Test
    @DisplayName("mapeia a data de inativação quando a chave está inativa")
    void mapsInactiveKey() {
        PixKey key = persistedKey(PixKeyType.EMAIL, "ana@exemplo.com");
        key.inactivate();

        PixKeyResponse response = mapper.toResponse(key);

        assertThat(response.status()).isEqualTo(PixKeyStatus.INACTIVE);
        assertThat(response.inactivatedAt()).isEqualTo(key.getInactivatedAt()).isNotNull();
    }
}