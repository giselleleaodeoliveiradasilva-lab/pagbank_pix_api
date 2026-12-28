package br.com.pixkeys.support;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

/**
 * Tokens assinados de verdade, para os testes que passam pela validação real do resource server (assinatura,
 * algoritmo e validade), em vez do atalho jwt() do spring-security-test.
 */
public final class TestTokens {

    /** O mesmo valor padrão do application.yml (fora do prod). */
    public static final String LOCAL_SECRET = "local-dev-only-secret-not-for-production-use";

    private TestTokens() {
    }

    /** O {@code sub} de todos os tokens daqui, exceto o {@link #bearerWithoutSubject}. */
    public static final String SUBJECT = "test-user";

    public static String bearer(String... scopes) {
        return "Bearer " + sign(LOCAL_SECRET, SUBJECT, Instant.now().plus(Duration.ofMinutes(5)), scopes);
    }

    public static String expiredBearer(String... scopes) {
        return "Bearer " + sign(LOCAL_SECRET, SUBJECT, Instant.now().minus(Duration.ofMinutes(5)), scopes);
    }

    public static String bearerSignedWith(String secret, String... scopes) {
        return "Bearer " + sign(secret, SUBJECT, Instant.now().plus(Duration.ofMinutes(5)), scopes);
    }

    /** Token válido em tudo, menos no {@code sub}, que falta: sem ele não há autor para a trilha de auditoria. */
    public static String bearerWithoutSubject(String... scopes) {
        return "Bearer " + sign(LOCAL_SECRET, null, Instant.now().plus(Duration.ofMinutes(5)), scopes);
    }

    private static String sign(String secret, String subject, Instant expiresAt, String... scopes) {
        SecretKey key = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
                .issuedAt(expiresAt.minus(Duration.ofMinutes(10)))
                .expiresAt(expiresAt)
                .claim("scope", String.join(" ", scopes));
        if (subject != null) {
            builder.subject(subject);
        }
        JwtClaimsSet claims = builder.build();
        return new NimbusJwtEncoder(new ImmutableSecret<>(key))
                .encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }
}
