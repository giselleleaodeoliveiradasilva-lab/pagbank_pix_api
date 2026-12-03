package br.com.pixkeys.integration;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O console H2 expõe o banco inteiro: ele só pode existir quando o perfil dev é pedido explicitamente.
 */
class ProfileConfigurationTest {

    private static boolean h2ConsoleIsRegistered(ApplicationContext context) {
        return context.getBeansOfType(ServletRegistrationBean.class).values().stream()
                .map(registration -> (ServletRegistrationBean<?>) registration)
                .flatMap(registration -> registration.getUrlMappings().stream())
                .anyMatch(mapping -> mapping.startsWith("/h2-console"));
    }

    @Nested
    @SpringBootTest
    @DisplayName("sem perfil informado")
    class DefaultProfile {

        @Autowired
        private ApplicationContext context;

        @Autowired
        private Environment environment;

        @Test
        @DisplayName("nenhum perfil fica ativo e o console H2 não é registrado")
        void noProfileAndNoH2Console() {
            assertThat(environment.getActiveProfiles()).isEmpty();
            assertThat(h2ConsoleIsRegistered(context)).isFalse();
        }
    }

    @Nested
    @SpringBootTest
    @ActiveProfiles("dev")
    @DisplayName("com o perfil dev")
    class DevProfile {

        @Autowired
        private ApplicationContext context;

        @Test
        @DisplayName("o console H2 é registrado em /h2-console")
        void h2ConsoleIsAvailable() {
            assertThat(h2ConsoleIsRegistered(context)).isTrue();
        }
    }
}
