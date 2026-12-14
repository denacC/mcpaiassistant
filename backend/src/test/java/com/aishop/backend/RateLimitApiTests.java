package com.aishop.backend;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aishop.backend.config.SecurityConfig;
import com.aishop.backend.controller.AiChatController;
import com.aishop.backend.controller.AiConversationController;
import com.aishop.backend.controller.AuthController;
import com.aishop.backend.dto.AiChatResponse;
import com.aishop.backend.dto.AuthResponse;
import com.aishop.backend.service.AiChatService;
import com.aishop.backend.service.AiConversationService;
import com.aishop.backend.service.AuthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(
    controllers = {AuthController.class, AiChatController.class, AiConversationController.class},
    properties = {
      "app.rate-limit.login-capacity=3",
      "app.rate-limit.login-period=1h",
      "app.rate-limit.chat-capacity=2",
      "app.rate-limit.chat-period=1h"
    })
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class RateLimitApiTests {

  private static final String LOGIN_BODY = "{\"email\":\"a@b.test\",\"password\":\"secret123\"}";
  private static final String CHAT_BODY = "{\"message\":\"Imate li laptop?\"}";

  @Autowired MockMvc mvc;
  @MockitoBean AuthService auth;
  @MockitoBean AiChatService chat;
  @MockitoBean AiConversationService conversations;
  @MockitoBean JwtDecoder decoder;

  private RequestPostProcessor user(String id) {
    return jwt().jwt(j -> j.subject(id).claim("role", "USER"));
  }

  private void login(String remoteAddr, int expectedStatus) throws Exception {
    mvc.perform(
            post("/api/auth/login")
                .with(request -> {
                  request.setRemoteAddr(remoteAddr);
                  return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(LOGIN_BODY))
        .andExpect(status().is(expectedStatus));
  }

  @Test
  void loginIsLimitedPerClientAddress() throws Exception {
    when(auth.login(any())).thenReturn(mock(AuthResponse.class));
    for (int i = 0; i < 3; i++) {
      login("10.0.0.1", 200);
    }
    mvc.perform(
            post("/api/auth/login")
                .with(request -> {
                  request.setRemoteAddr("10.0.0.1");
                  return request;
                })
                .contentType(MediaType.APPLICATION_JSON)
                .content(LOGIN_BODY))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().exists("Retry-After"))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(429))
        .andExpect(jsonPath("$.title").value("Too Many Requests"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());

    login("10.0.0.2", 200);
    verify(auth, times(4)).login(any());
  }

  @Test
  void chatIsLimitedPerUser() throws Exception {
    when(chat.chat(any(), any(), any(), any())).thenReturn(new AiChatResponse("ok"));
    for (int i = 0; i < 2; i++) {
      mvc.perform(
              post("/api/ai/chat")
                  .with(user("7"))
                  .contentType(MediaType.APPLICATION_JSON)
                  .content(CHAT_BODY))
          .andExpect(status().isOk());
    }
    mvc.perform(
            post("/api/ai/chat")
                .with(user("7"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(CHAT_BODY))
        .andExpect(status().isTooManyRequests())
        .andExpect(header().string("Retry-After", startsWith("")));

    mvc.perform(
            post("/api/ai/chat")
                .with(user("8"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(CHAT_BODY))
        .andExpect(status().isOk());
    verify(chat, times(3)).chat(any(), any(), any(), any());
  }

  @Test
  void unauthenticatedChatIsRejectedBeforeConsumingAnyBudget() throws Exception {
    for (int i = 0; i < 5; i++) {
      mvc.perform(post("/api/ai/chat").contentType(MediaType.APPLICATION_JSON).content(CHAT_BODY))
          .andExpect(status().isUnauthorized());
    }
  }

  private void chat(String path, String userId, int expectedStatus) throws Exception {
    mvc.perform(
            post(path)
                .with(user(userId))
                .contentType(MediaType.APPLICATION_JSON)
                .content(CHAT_BODY))
        .andExpect(status().is(expectedStatus));
  }

  @Test
  void conversationChatIsLimitedPerUserAndSharesBudgetAcrossConversations() throws Exception {
    when(conversations.send(anyLong(), anyLong(), any(), any(), any()))
        .thenReturn(new AiChatResponse("ok"));
    chat("/api/ai/conversations/1/chat", "21", 200);
    chat("/api/ai/conversations/2/chat", "21", 200);
    chat("/api/ai/conversations/3/chat", "21", 429);
    chat("/api/ai/conversations/1/chat", "21", 429);
    chat("/api/ai/conversations/1/chat", "22", 200);
    verify(conversations, times(3)).send(anyLong(), anyLong(), any(), any(), any());
  }

  @Test
  void legacyAndConversationChatShareOneBudget() throws Exception {
    when(chat.chat(any(), any(), any(), any())).thenReturn(new AiChatResponse("ok"));
    when(conversations.send(anyLong(), anyLong(), any(), any(), any()))
        .thenReturn(new AiChatResponse("ok"));
    chat("/api/ai/chat", "31", 200);
    chat("/api/ai/conversations/4/chat", "31", 200);
    chat("/api/ai/chat", "31", 429);
    chat("/api/ai/conversations/5/chat", "31", 429);
  }

  @Test
  void otherConversationEndpointsDoNotConsumeChatBudget() throws Exception {
    when(conversations.create(anyLong())).thenReturn(null);
    for (int i = 0; i < 4; i++) {
      chat("/api/ai/conversations", "41", 200);
    }
    when(conversations.send(anyLong(), anyLong(), any(), any(), any()))
        .thenReturn(new AiChatResponse("ok"));
    chat("/api/ai/conversations/1/chat", "41", 200);
  }
}
