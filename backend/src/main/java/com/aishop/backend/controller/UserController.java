package com.aishop.backend.controller;

import com.aishop.backend.dto.UpdateProfileRequest;
import com.aishop.backend.dto.UserResponse;
import com.aishop.backend.entity.User;
import com.aishop.backend.exception.UnauthorizedException;
import com.aishop.backend.repository.UserRepository;
import com.aishop.backend.security.CurrentUser;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Users")
@RestController
@RequestMapping("/api/users")
public class UserController {

  private final UserRepository userRepository;

  public UserController(UserRepository userRepository) {
    this.userRepository = userRepository;
  }

  @GetMapping
  public List<UserResponse> getUsers() {
    return userRepository.findAll().stream().map(UserResponse::from).toList();
  }

  @PutMapping("/me")
  @Transactional
  public UserResponse updateProfile(
      @AuthenticationPrincipal Jwt jwt, @Valid @RequestBody UpdateProfileRequest request) {
    User user = currentUser(jwt);
    user.setFirstName(request.firstName().trim());
    user.setLastName(request.lastName().trim());
    return UserResponse.from(userRepository.save(user));
  }

  @GetMapping("/me")
  public UserResponse getCurrentUser(@AuthenticationPrincipal Jwt jwt) {
    return UserResponse.from(currentUser(jwt));
  }

  private User currentUser(Jwt jwt) {
    return userRepository
        .findById(CurrentUser.id(jwt))
        .orElseThrow(() -> new UnauthorizedException("User account not found."));
  }
}
