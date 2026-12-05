package com.voiceaudit.api;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Declares the {@code X-API-Key} scheme so Swagger UI shows an "Authorize" button
 * and "Try it out" requests carry the key.
 */
@Configuration
public class OpenApiConfig {

    private static final String SCHEME = "apiKey";

    @Bean
    public OpenAPI voiceAuditOpenApi() {
        return new OpenAPI()
                .info(new Info().title("Voice Agent Audit API").version("1.0.0"))
                .components(new Components().addSecuritySchemes(SCHEME, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.HEADER)
                        .name(ApiKeyAuthFilter.HEADER)))
                .addSecurityItem(new SecurityRequirement().addList(SCHEME));
    }
}
