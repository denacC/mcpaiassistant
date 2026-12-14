package com.aishop.backend.controller;

import com.aishop.backend.dto.AiChatRequest;
import com.aishop.backend.dto.AiChatResponse;
import com.aishop.backend.security.CurrentUser;
import com.aishop.backend.service.AiChatService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@Tag(name = "AI assistant")
@RestController
@RequestMapping("/api/ai")
public class AiChatController {

  private final AiChatService aiChatService;

  public AiChatController(AiChatService aiChatService) {
    this.aiChatService = aiChatService;
  }

  @PostMapping("/chat")
  public AiChatResponse chat(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AiChatRequest request) {
    long userId = CurrentUser.id(jwt);

    if (request.cartAction() != null) {
      log.info(
          "Preparing structured cart action type={} for userId={}",
          request.cartAction().type(),
          userId);
      return aiChatService.prepareCartAction(userId, request.cartAction());
    }

    return aiChatService.chat(request.message(), jwt.getTokenValue(), userId, request.history());
  }
}
