package com.aishop.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aishop.backend.config.SecurityConfig;
import com.aishop.backend.controller.CategoryController;
import com.aishop.backend.service.CategoryService;
import java.io.InputStream;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
    controllers = CategoryController.class,
    properties = "app.cors.allowed-origins=https://shop.example.test")
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class CorsAndJwtConfigTests {

  @Autowired MockMvc mvc;
  @MockitoBean CategoryService categories;
  @MockitoBean JwtDecoder decoder;

  @Test
  void preflightFromConfiguredOriginIsAllowed() throws Exception {
    mvc.perform(
            options("/api/categories")
                .header("Origin", "https://shop.example.test")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "authorization"))
        .andExpect(status().isOk())
        .andExpect(header().string("Access-Control-Allow-Origin", "https://shop.example.test"))
        .andExpect(header().exists("Access-Control-Allow-Methods"));
  }

  @Test
  void preflightFromUnknownOriginIsRejected() throws Exception {
    mvc.perform(
            options("/api/categories")
                .header("Origin", "https://evil.example.test")
                .header("Access-Control-Request-Method", "GET"))
        .andExpect(status().isForbidden())
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  @Test
  void simpleRequestFromUnknownOriginGetsNoCorsHeaders() throws Exception {
    mvc.perform(get("/api/categories").header("Origin", "https://evil.example.test"))
        .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
  }

  @Test
  void accessTokenLivesFifteenMinutesByDefault() throws Exception {
    Properties properties = new Properties();
    try (InputStream in = new ClassPathResource("application.properties").getInputStream()) {
      properties.load(in);
    }
    assertEquals("900", properties.getProperty("app.jwt.expiration-seconds"));
  }
}
