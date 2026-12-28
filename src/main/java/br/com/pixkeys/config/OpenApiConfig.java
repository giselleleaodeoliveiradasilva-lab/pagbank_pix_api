package br.com.pixkeys.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    static final String BEARER_AUTH = "bearerAuth";

    @Bean
    public OpenAPI pixKeyOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("PIX Key API")
                        .version("1.0.0")
                        .description("API REST para gerenciamento de chaves PIX (CPF, e-mail, telefone e chave "
                                + "aleatória). Todas as rotas exigem um token JWT: leitura com o escopo "
                                + "pix-keys:read, cadastro/inativação com pix-keys:write e trilha de auditoria com "
                                + "pix-keys:audit. No perfil dev, gere um "
                                + "token em POST /dev/token e use o botão Authorize."))
                .components(new Components().addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }
}
