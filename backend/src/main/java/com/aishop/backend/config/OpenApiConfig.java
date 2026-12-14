package com.aishop.backend.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

  private static final String BEARER_SCHEME = "bearerAuth";

  @Bean
  public OpenAPI aiShopOpenApi() {
    return new OpenAPI()
        .info(
            new Info()
                .title("AIShop API")
                .description(
                    "REST API of the AIShop e-commerce backend: catalog, cart, orders, Stripe"
                        + " payments and the MCP-backed AI shopping assistant.")
                .version("v1"))
        .components(
            new Components()
                .addSecuritySchemes(
                    BEARER_SCHEME,
                    new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("Access token returned by /api/auth/login.")))
        .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME));
  }
}
