package com.aishop.backend;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aishop.backend.config.McpInternalToken;
import com.aishop.backend.config.SecurityConfig;
import com.aishop.backend.controller.UserController;
import com.aishop.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(
    controllers = UserController.class,
    properties = "app.mcp.internal-token=internal-test-token")
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class McpAccessApiTests {

  @Autowired MockMvc mvc;
  @Autowired McpInternalToken token;
  @MockitoBean UserRepository users;
  @MockitoBean JwtDecoder decoder;

  @Test
  void regularUserWithValidJwtCannotCallMcpDirectly() throws Exception {
    mvc.perform(
            post("/mcp")
                .with(jwt().jwt(j -> j.subject("7").claim("role", "USER")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(403));
  }

  @Test
  void wrongInternalTokenIsRejected() throws Exception {
    mvc.perform(
            post("/mcp")
                .header(McpInternalToken.HEADER, "guess")
                .with(jwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void anonymousRequestWithoutTokenIsRejected() throws Exception {
    mvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON).content("{}"))
        .andExpect(status().isForbidden());
  }

  @Test
  void backendTokenPassesTheGuard() throws Exception {
    mvc.perform(
            post("/mcp")
                .header(McpInternalToken.HEADER, "internal-test-token")
                .with(jwt())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
        .andExpect(status().is(org.hamcrest.Matchers.not(403)));
  }

  @Test
  void blankConfigurationGeneratesRandomToken() {
    var a = new McpInternalToken("");
    var b = new McpInternalToken(null);
    org.junit.jupiter.api.Assertions.assertNotEquals(a.value(), b.value());
    org.junit.jupiter.api.Assertions.assertTrue(a.matches(a.value()));
    org.junit.jupiter.api.Assertions.assertFalse(a.matches(b.value()));
    org.junit.jupiter.api.Assertions.assertFalse(a.matches(null));
    org.junit.jupiter.api.Assertions.assertTrue(token.matches("internal-test-token"));
  }
}
