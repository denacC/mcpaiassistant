package com.aishop.backend.security;

import com.aishop.backend.entity.User;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

  private final JwtEncoder jwtEncoder;
  private final long expirationSeconds;

  public JwtService(
      JwtEncoder jwtEncoder, @Value("${app.jwt.expiration-seconds}") long expirationSeconds) {

    this.jwtEncoder = jwtEncoder;
    this.expirationSeconds = expirationSeconds;
  }

  public String generateToken(User user) {

    Instant now = Instant.now();

    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer("aishop-api")
            .subject(user.getId().toString())
            .issuedAt(now)
            .expiresAt(now.plusSeconds(expirationSeconds))
            .claim("email", user.getEmail())
            .claim("role", user.getRole().name())
            .build();

    JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();

    return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
  }
}
