package com.aishop.backend.config;

import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableConfigurationProperties(RateLimitProperties.class)
public class SecurityConfig {

  @Bean
  public McpInternalToken mcpInternalToken(@Value("${app.mcp.internal-token:}") String configured) {
    return new McpInternalToken(configured);
  }

  @Bean
  public CorsConfigurationSource corsConfigurationSource(
      @Value("${app.cors.allowed-origins:}") List<String> allowedOrigins,
      @Value("${app.cors.allowed-methods:GET,POST,PUT,DELETE,OPTIONS}") List<String> allowedMethods,
      @Value("${app.cors.allowed-headers:Authorization,Content-Type,X-AI-Request-ID}")
          List<String> allowedHeaders,
      @Value("${app.cors.max-age-seconds:3600}") long maxAgeSeconds) {
    CorsConfiguration cors = new CorsConfiguration();
    cors.setAllowedOrigins(allowedOrigins.stream().filter(o -> !o.isBlank()).toList());
    cors.setAllowedMethods(allowedMethods);
    cors.setAllowedHeaders(allowedHeaders);
    cors.setExposedHeaders(
        List.of(
            "X-AI-Request-ID",
            "Retry-After",
            "X-Total-Count",
            "X-Total-Pages",
            "X-Page",
            "X-Page-Size"));
    cors.setAllowCredentials(false);
    cors.setMaxAge(maxAgeSeconds);

    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    source.registerCorsConfiguration("/api/**", cors);
    return source;
  }

  @Bean
  public SecurityFilterChain securityFilterChain(
      HttpSecurity http,
      ObjectMapper objectMapper,
      McpInternalToken mcpInternalToken,
      RateLimitProperties rateLimits)
      throws Exception {

    ProblemDetailSecurityHandler problemHandler = new ProblemDetailSecurityHandler(objectMapper);

    JwtAuthenticationConverter converter = new JwtAuthenticationConverter();

    converter.setJwtGrantedAuthoritiesConverter(jwt -> {
      String role = jwt.getClaimAsString("role");

      if ("ADMIN".equals(role)) {
        return List.of(new SimpleGrantedAuthority("ROLE_ADMIN"));
      }

      if ("USER".equals(role)) {
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
      }

      return List.of();
    });

    http.csrf(csrf -> csrf.disable())
        .cors(cors -> {})
        .sessionManagement(
            session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(auth ->
            auth.requestMatchers(HttpMethod.POST, "/api/checkout/webhook")
                .permitAll()
                .requestMatchers(HttpMethod.POST, "/api/checkout/refund")
                .hasRole("ADMIN")
                .requestMatchers(
                    HttpMethod.GET,
                    "/actuator/health",
                    "/actuator/health/**",
                    "/v3/api-docs",
                    "/v3/api-docs/**",
                    "/swagger-ui.html",
                    "/swagger-ui/**")
                .permitAll()
                .requestMatchers(
                    HttpMethod.POST,
                    "/api/auth/register",
                    "/api/auth/login",
                    "/api/auth/refresh",
                    "/api/auth/logout")
                .permitAll()
                .requestMatchers(
                    HttpMethod.GET,
                    "/api/categories",
                    "/api/categories/**",
                    "/api/products",
                    "/api/products/**")
                .permitAll()
                .requestMatchers(
                    HttpMethod.POST,
                    "/api/categories",
                    "/api/categories/**",
                    "/api/products",
                    "/api/products/**")
                .hasRole("ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/categories/**", "/api/products/**")
                .hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/categories/**", "/api/products/**")
                .hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/orders")
                .authenticated()
                .requestMatchers(HttpMethod.GET, "/api/orders/my", "/api/orders/my/**")
                .authenticated()
                .requestMatchers(HttpMethod.GET, "/api/orders")
                .hasRole("ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/orders/*/status")
                .hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/users")
                .hasRole("ADMIN")
                .anyRequest()
                .authenticated())
        .exceptionHandling(exceptions ->
            exceptions.authenticationEntryPoint(problemHandler).accessDeniedHandler(problemHandler))
        .addFilterBefore(
            new McpInternalAccessFilter(mcpInternalToken, problemHandler),
            BearerTokenAuthenticationFilter.class)
        .addFilterAfter(
            new RateLimitFilter(rateLimits, problemHandler, System::nanoTime),
            BearerTokenAuthenticationFilter.class)
        .oauth2ResourceServer(oauth2 ->
            oauth2
                .jwt(jwt -> jwt.jwtAuthenticationConverter(converter))
                .authenticationEntryPoint(problemHandler)
                .accessDeniedHandler(problemHandler));

    return http.build();
  }
}
