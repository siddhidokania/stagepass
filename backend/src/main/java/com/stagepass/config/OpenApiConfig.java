package com.stagepass.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI stagePassOpenApi() {
        return new OpenAPI().info(new Info()
                .title("StagePass Booking Engine API")
                .version("1.0.0")
                .description("High-concurrency ticket booking: Redis SETNX seat holds, PostgreSQL optimistic "
                        + "locking and idempotent booking confirmation.")
                .license(new License().name("MIT")))
                .components(new Components().addSecuritySchemes("bearerAuth", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
}
