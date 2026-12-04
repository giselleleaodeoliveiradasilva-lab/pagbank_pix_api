package br.com.pixkeys.security;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/** Chave HMAC que assina e valida os tokens (HS256). */
public final class JwtSecretKey {

    /** O HS256 exige uma chave de pelo menos 256 bits. */
    static final int MIN_BYTES = 32;

    private JwtSecretKey() {
    }

    /**
     * Falha na inicialização se a chave for curta: uma chave fraca deixaria qualquer um forjar tokens. A mensagem
     * nunca traz a chave.
     */
    public static SecretKey from(String secret) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < MIN_BYTES) {
            throw new IllegalStateException(
                    "pixkeys.security.jwt.secret (JWT_SECRET) precisa ter pelo menos " + MIN_BYTES + " bytes");
        }
        return new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
}
