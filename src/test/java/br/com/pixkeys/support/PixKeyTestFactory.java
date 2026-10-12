package br.com.pixkeys.support;

import br.com.pixkeys.entity.PixKey;
import br.com.pixkeys.enums.PixKeyType;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.UUID;

/**
 * Fixtures de teste. A entidade não tem setters, então simulamos o que o JPA faz no persist.
 */
public final class PixKeyTestFactory {

    public static final String VALID_CPF = "52998224725";

    private PixKeyTestFactory() {
    }

    /** Chave ativa já "persistida" (id e createdAt preenchidos). */
    public static PixKey persistedKey(PixKeyType type, String value) {
        return simulatePersist(PixKey.create(type, value));
    }

    public static PixKey simulatePersist(PixKey key) {
        ReflectionTestUtils.setField(key, "id", UUID.randomUUID());
        ReflectionTestUtils.setField(key, "createdAt", Instant.now());
        return key;
    }
}