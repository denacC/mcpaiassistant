package com.aishop.backend.controller;

import com.aishop.backend.security.CurrentUser;
import com.aishop.backend.service.PendingCartActionService;
import com.aishop.backend.service.PendingCartActionService.ConfirmationResult;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "AI assistant")
@RestController
@RequestMapping("/api/ai/cart-actions")
public class CartActionController {

  private final PendingCartActionService pendingActions;

  public CartActionController(PendingCartActionService pendingActions) {
    this.pendingActions = pendingActions;
  }

  @PostMapping("/{actionId}/confirm")
  public ConfirmationResult confirm(
      @AuthenticationPrincipal Jwt jwt, @PathVariable String actionId) {
    return pendingActions.confirm(CurrentUser.id(jwt), actionId);
  }
}
