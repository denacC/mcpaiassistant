package com.aishop.backend.security;

import com.aishop.backend.exception.UnauthorizedException;
import org.springframework.security.oauth2.jwt.Jwt;

public final class CurrentUser {

  private CurrentUser() {}

  public static long id(Jwt jwt) {
    if (jwt == null) {
      throw new UnauthorizedException("Authentication required.");
    }
    try {
      long userId = Long.parseLong(jwt.getSubject());
      if (userId > 0) {
        return userId;
      }
    } catch (NumberFormatException ignored) {

    }
    throw new UnauthorizedException("Invalid token subject.");
  }

  public static boolean isAdmin(Jwt jwt) {
    return jwt != null && "ADMIN".equals(jwt.getClaimAsString("role"));
  }
}
