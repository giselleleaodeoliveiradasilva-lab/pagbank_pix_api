package br.com.pixkeys.security;

import br.com.pixkeys.dto.response.DevTokenResponse;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Emite tokens locais, assinados com a mesma chave que a API valida. Existe só no perfil dev: em produção os
 * tokens vêm de um provedor de identidade, e a API apenas os valida.
 */
@Service
@Profile("dev")
public class DevTokenService {

    static final String ISSUER = "pix-key-api-dev";
    static final String SUBJECT = "dev-user";

    private final JwtEncoder encoder;
    private final Clock clock;
    private final Duration ttl;

    public DevTokenService(SecretKey jwtSecretKey,
                           Clock clock,
                           @Value("${pixkeys.security.jwt.dev-token-ttl:PT1H}") Duration ttl) {
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(jwtSecretKey));
        this.clock = clock;
        this.ttl = ttl;
    }

    /** @param scopes escopos já validados; vazio ou nulo gera um token com todos */
    public DevTokenResponse issue(List<String> scopes) {
        List<String> granted = (scopes == null || scopes.isEmpty()) ? Scopes.ALL : scopes.stream().distinct().toList();
        String scope = String.join(" ", granted);
        Instant now = clock.instant();

        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER)
                .subject(SUBJECT)
                .issuedAt(now)
                .expiresAt(now.plus(ttl))
                .claim("scope", scope)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String token = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();

        return new DevTokenResponse(token, "Bearer", ttl.toSeconds(), scope);
    }
}
