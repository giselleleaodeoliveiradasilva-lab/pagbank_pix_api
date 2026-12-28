package br.com.pixkeys.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import javax.crypto.SecretKey;

import static br.com.pixkeys.security.Scopes.authority;

/**
 * A API é um resource server: valida tokens JWT (HS256) e autoriza pelos escopos. Não emite tokens em produção;
 * no perfil dev, o {@link DevTokenController} emite tokens locais para teste.
 */
@Configuration
public class SecurityConfig {

    private static final String API = "/api/v1/pix-keys/**";
    private static final String API_ROOT = "/api/v1/pix-keys";
    private static final String AUDIT = "/api/v1/pix-keys/*/audit";

    @Bean
    public SecretKey jwtSecretKey(@Value("${pixkeys.security.jwt.secret}") String secret) {
        return JwtSecretKey.from(secret);
    }

    /**
     * Valida assinatura, algoritmo e validade (exp/nbf), e exige o {@code sub}: ele é o autor gravado na trilha de
     * auditoria, então um token sem ele é recusado com 401 na entrada, e não com 500 no meio da operação.
     */
    @Bean
    public JwtDecoder jwtDecoder(SecretKey jwtSecretKey) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(jwtSecretKey)
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefault(),
                new JwtClaimValidator<String>(JwtClaimNames.SUB, sub -> sub != null && !sub.isBlank())));
        return decoder;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   ProblemSecurityHandler problemHandler) throws Exception {
        // Matcher explícito: com o servlet do console H2 registrado (dev), o matcher por String do Spring
        // Security não consegue decidir se o padrão é do Spring MVC e falha na inicialização.
        PathPatternRequestMatcher.Builder path = PathPatternRequestMatcher.withDefaults();

        http
                // Sem sessão e sem cookie: cada requisição traz o próprio token, então não há CSRF a proteger.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                // O console H2 (só no dev) é montado em frames da mesma origem.
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(
                                path.matcher("/actuator/health"),
                                path.matcher("/actuator/health/**"),
                                path.matcher("/actuator/info"),
                                path.matcher("/v3/api-docs"),
                                path.matcher("/v3/api-docs/**"),
                                path.matcher("/swagger-ui.html"),
                                path.matcher("/swagger-ui/**"),
                                path.matcher("/h2-console/**"),
                                path.matcher(HttpMethod.POST, "/dev/token"),
                                path.matcher("/error")).permitAll()
                        .requestMatchers(path.matcher("/actuator/prometheus"))
                        .hasAuthority(authority(Scopes.METRICS_READ))
                        // Antes da regra geral de GET, que liberaria a trilha para o pix-keys:read.
                        .requestMatchers(path.matcher(HttpMethod.GET, AUDIT))
                        .hasAuthority(authority(Scopes.PIX_KEYS_AUDIT))
                        .requestMatchers(path.matcher(HttpMethod.GET, API_ROOT), path.matcher(HttpMethod.GET, API))
                        .hasAuthority(authority(Scopes.PIX_KEYS_READ))
                        .requestMatchers(path.matcher(HttpMethod.POST, API_ROOT), path.matcher(HttpMethod.PATCH, API))
                        .hasAuthority(authority(Scopes.PIX_KEYS_WRITE))
                        // Qualquer outra rota exige ao menos um token válido: uma rota nova nunca nasce pública.
                        .anyRequest().authenticated())
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> { })
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(problemHandler)
                        .accessDeniedHandler(problemHandler));

        return http.build();
    }
}
