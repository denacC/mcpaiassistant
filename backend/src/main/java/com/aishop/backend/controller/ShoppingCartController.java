package com.aishop.backend.controller;

import com.aishop.backend.dto.AddCartItemRequest;
import com.aishop.backend.dto.ShoppingCartResponse;
import com.aishop.backend.dto.UpdateCartItemRequest;
import com.aishop.backend.security.CurrentUser;
import com.aishop.backend.service.ShoppingCartService;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Cart")
@RestController
@RequestMapping("/api/cart")
public class ShoppingCartController {

  private final ShoppingCartService cartService;

  public ShoppingCartController(ShoppingCartService cartService) {
    this.cartService = cartService;
  }

  @GetMapping
  public ShoppingCartResponse getCart(@AuthenticationPrincipal Jwt jwt) {
    return cartService.getCart(CurrentUser.id(jwt));
  }

  @PostMapping("/items")
  public ShoppingCartResponse addItem(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody AddCartItemRequest request) {
    return cartService.addItem(CurrentUser.id(jwt), request);
  }

  @PutMapping("/items/{itemId}")
  public ShoppingCartResponse updateItem(
      @AuthenticationPrincipal Jwt jwt,
      @PathVariable Long itemId,
      @Valid @RequestBody UpdateCartItemRequest request) {
    return cartService.updateItem(CurrentUser.id(jwt), itemId, request);
  }

  @DeleteMapping("/items/{itemId}")
  public ShoppingCartResponse removeItem(
      @AuthenticationPrincipal Jwt jwt, @PathVariable Long itemId) {
    return cartService.removeItem(CurrentUser.id(jwt), itemId);
  }

  @DeleteMapping
  public ShoppingCartResponse clearCart(@AuthenticationPrincipal Jwt jwt) {
    return cartService.clearCart(CurrentUser.id(jwt));
  }
}
