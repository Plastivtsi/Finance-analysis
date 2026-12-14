package com.spendwise.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** NFR-08: документований OpenAPI. Swagger UI: /swagger-ui.html */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI spendWiseOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("SpendWise API")
                        .version("1.0.0")
                        .description("""
                                REST API інтелектуальної системи обліку, аналізу та розподілу витрат SpendWise.

                                **Автентифікація:** виконайте `POST /api/auth/login`, скопіюйте `accessToken` \
                                і натисніть **Authorize**. Демо-акаунт: `andriana@spendwise.demo` / `Demo1234!`.

                                **Помилки** повертаються у форматі `application/problem+json` з полями \
                                `type, title, status, code, detail, instance, traceId` (+ `errors`, `retryAfterSeconds`)."""))
                .components(new Components().addSecuritySchemes("bearerAuth",
                        new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList("bearerAuth"));
    }
}
