package com.aishop.backend.controller;

import com.aishop.backend.dto.AiChatRequest;
import com.aishop.backend.dto.AiChatResponse;
import com.aishop.backend.security.CurrentUser;
import com.aishop.backend.service.AiConversationService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "AI assistant")
@RestController
@RequestMapping("/api/ai/conversations")
public class AiConversationController {
  private final AiConversationService service;

  public AiConversationController(AiConversationService service) {
    this.service = service;
  }

  @GetMapping
  public List<AiConversationService.Conversation> list(@AuthenticationPrincipal Jwt jwt) {
    return service.list(CurrentUser.id(jwt));
  }

  @PostMapping
  public AiConversationService.Conversation create(@AuthenticationPrincipal Jwt jwt) {
    return service.create(CurrentUser.id(jwt));
  }

  @GetMapping("/{id}")
  public AiConversationService.Detail get(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
    return service.get(CurrentUser.id(jwt), id);
  }

  @DeleteMapping("/{id}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void delete(@AuthenticationPrincipal Jwt jwt, @PathVariable long id) {
    service.delete(CurrentUser.id(jwt), id);
  }

  @PostMapping("/{id}/chat")
  public AiChatResponse send(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable long id,
      @Valid @RequestBody AiChatRequest request,
      @RequestHeader(value = "X-Chat-Request-ID", required = false) UUID requestId) {
    long user = CurrentUser.id(jwt);
    return service.send(
        user, id, jwt.getTokenValue(), request, requestId == null ? UUID.randomUUID() : requestId);
  }
}
