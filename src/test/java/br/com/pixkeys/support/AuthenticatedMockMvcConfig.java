package br.com.pixkeys.support;

import br.com.pixkeys.security.Scopes;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * Para os testes de comportamento da API: toda requisição do MockMvc sai autenticada com todos os escopos, e o
 * teste continua focado no que verifica. As regras de acesso em si (401, 403, escopos) ficam no SecurityTest, que
 * não usa esta configuração.
 */
@TestConfiguration
public class AuthenticatedMockMvcConfig {

    @Bean
    MockMvcBuilderCustomizer authenticateEveryRequest() {
        SimpleGrantedAuthority[] authorities = Scopes.ALL.stream()
                .map(scope -> new SimpleGrantedAuthority(Scopes.authority(scope)))
                .toArray(SimpleGrantedAuthority[]::new);
        return builder -> builder.defaultRequest(get("/").with(jwt().authorities(authorities)));
    }
}
