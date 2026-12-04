package br.com.pixkeys.integration;

import br.com.pixkeys.security.DevTokenController;
import br.com.pixkeys.support.AuthenticatedMockMvcConfig;
import br.com.pixkeys.support.PostgresContainerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.web.servlet.ServletRegistrationBean;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * O console H2 e o Swagger expõem o banco e o contrato: eles só podem existir fora de produção,
 * e o console H2 só quando o perfil dev é pedido explicitamente.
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

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @Import(AuthenticatedMockMvcConfig.class)
    @ActiveProfiles("prod")
    @DisplayName("com o perfil prod")
    class ProdProfile {

        // Sem @ServiceConnection de propósito: ele ignoraria a URL do application-prod.yml. Aqui o container
        // entra pelas mesmas variáveis que a produção usa. O Ryuk do Testcontainers remove o container no fim.
        private static final String PROD_JWT_SECRET = "prod-profile-test-secret-0123456789abcdef";

        private static final PostgreSQLContainer<?> POSTGRES =
                new PostgreSQLContainer<>(PostgresContainerConfig.POSTGRES_IMAGE);

        @DynamicPropertySource
        static void databaseFromEnvironmentVariables(DynamicPropertyRegistry registry) {
            POSTGRES.start();
            registry.add("DB_URL", POSTGRES::getJdbcUrl);
            registry.add("DB_USERNAME", POSTGRES::getUsername);
            registry.add("DB_PASSWORD", POSTGRES::getPassword);
            registry.add("JWT_SECRET", () -> PROD_JWT_SECRET);
        }

        @Autowired
        private ApplicationContext context;

        @Autowired
        private DataSource dataSource;

        @Autowired
        private Environment environment;

        @Autowired
        private MockMvc mockMvc;

        @Test
        @DisplayName("o datasource é o PostgreSQL das variáveis DB_URL, DB_USERNAME e DB_PASSWORD")
        void datasourceComesFromEnvironmentVariables() throws SQLException {
            try (Connection connection = dataSource.getConnection()) {
                assertThat(connection.getMetaData().getDatabaseProductName()).isEqualTo("PostgreSQL");
                assertThat(connection.getMetaData().getURL()).isEqualTo(POSTGRES.getJdbcUrl());
                assertThat(connection.getMetaData().getUserName()).isEqualTo(POSTGRES.getUsername());
            }
        }

        @Test
        @DisplayName("o Flyway cria o schema e a API responde sobre o PostgreSQL")
        void flywaySchemaIsUsable() throws Exception {
            mockMvc.perform(get("/api/v1/pix-keys"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.page.totalElements").isNumber());
        }

        @Test
        @DisplayName("a chave dos tokens vem da variável JWT_SECRET, e não do padrão local")
        void jwtSecretComesFromEnvironmentVariable() {
            assertThat(environment.getProperty("pixkeys.security.jwt.secret")).isEqualTo(PROD_JWT_SECRET);
        }

        @Test
        @DisplayName("sem o perfil dev, não existe emissor de tokens")
        void noDevTokenEndpoint() {
            assertThat(context.getBeanNamesForType(DevTokenController.class)).isEmpty();
        }

        @Test
        @DisplayName("o console H2 não é registrado")
        void noH2Console() {
            assertThat(h2ConsoleIsRegistered(context)).isFalse();
        }

        @Test
        @DisplayName("OpenAPI e Swagger UI ficam desligados")
        void apiDocsAndSwaggerUiAreDisabled() throws Exception {
            mockMvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
            mockMvc.perform(get("/swagger-ui.html")).andExpect(status().isNotFound());
            mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
        }

        /*
         * Só a configuração é verificada aqui: o Logback é inicializado uma vez por JVM, e o contexto de outro
         * teste já fixou o formato em texto. O JSON em si é conferido rodando a imagem (docker compose).
         */
        @Test
        @DisplayName("o log é configurado em JSON no formato ECS")
        void logsAreConfiguredAsEcsJson() {
            assertThat(environment.getProperty("logging.structured.format.console")).isEqualTo("ecs");
        }

        @Test
        @DisplayName("o pacote da aplicação loga em INFO, sem DEBUG")
        void applicationLogsAtInfo() {
            Logger appLogger = LoggerFactory.getLogger("br.com.pixkeys");

            assertThat(appLogger.isInfoEnabled()).isTrue();
            assertThat(appLogger.isDebugEnabled()).isFalse();
        }
    }
}
