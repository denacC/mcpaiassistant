package com.aishop.backend;

import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.aishop.backend.config.SecurityConfig;
import com.aishop.backend.controller.PaymentController;
import com.aishop.backend.service.StripeService;
import com.aishop.backend.web.RequestIdFilter;
import com.stripe.Stripe;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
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
    value = PaymentController.class,
    properties = "stripe.webhook.secret=whsec_contract_test")
@Import(SecurityConfig.class)
@ActiveProfiles("test")
class PaymentApiSecurityTests {
  private static final String REQUEST_ID = RequestIdFilter.HEADER;

  @Autowired MockMvc mvc;
  @MockitoBean StripeService stripe;
  @MockitoBean JwtDecoder decoder;

  @Test
  void checkoutAndStatusRequireAuthentication() throws Exception {
    mvc.perform(post("/api/checkout/create-session?orderId=4").header(REQUEST_ID, "trace-401"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(401))
        .andExpect(jsonPath("$.title").value("Unauthorized"))
        .andExpect(jsonPath("$.detail").value("Authentication required."))
        .andExpect(jsonPath("$.instance").value("/api/checkout/create-session"))
        .andExpect(jsonPath("$.requestId").value("trace-401"))
        .andExpect(jsonPath("$.timestamp").isNotEmpty());
    mvc.perform(get("/api/checkout/session-status?sessionId=cs_test_4"))
        .andExpect(status().isUnauthorized())
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.title").value("Unauthorized"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
    verifyNoInteractions(stripe);
  }

  @Test
  void webhookRejectsMissingAndForgedSignatures() throws Exception {
    mvc.perform(post("/api/checkout/webhook").contentType("application/json").content("{}"))
        .andExpect(status().isBadRequest());
    mvc.perform(
            post("/api/checkout/webhook")
                .header("Stripe-Signature", "t=1,v1=forged")
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(stripe);
  }

  @Test
  void signedWebhookDoesNotRequireBearerToken() throws Exception {
    String body =
        "{\"id\":\"evt_test\",\"object\":\"event\",\"api_version\":\""
            + Stripe.API_VERSION
            + "\",\"type\":\"checkout.session.completed\",\"data\":{\"object\":{\"id\":\"cs_test_4\",\"object\":\"checkout.session\"}}}";
    long time = Instant.now().getEpochSecond();
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(
        new SecretKeySpec("whsec_contract_test".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String hash =
        HexFormat.of().formatHex(mac.doFinal((time + "." + body).getBytes(StandardCharsets.UTF_8)));
    mvc.perform(
            post("/api/checkout/webhook")
                .header("Stripe-Signature", "t=" + time + ",v1=" + hash)
                .contentType("application/json")
                .content(body))
        .andExpect(status().isNoContent());
    verify(stripe).handleEvent(any());
  }

  @Test
  void refundIsAdminOnlyAndCancellationUsesAuthenticatedIdentity() throws Exception {
    mvc.perform(post("/api/checkout/refund?orderId=4")).andExpect(status().isUnauthorized());
    mvc.perform(
            post("/api/checkout/refund?orderId=4")
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.jwt())
                .header(REQUEST_ID, "trace-403"))
        .andExpect(status().isForbidden())
        .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
        .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
        .andExpect(jsonPath("$.status").value(403))
        .andExpect(jsonPath("$.title").value("Forbidden"))
        .andExpect(jsonPath("$.requestId").value("trace-403"))
        .andExpect(jsonPath("$.timestamp").isNotEmpty());
    mvc.perform(
            post("/api/checkout/refund?orderId=4")
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.jwt()
                        .authorities(
                            new org.springframework.security.core.authority.SimpleGrantedAuthority(
                                "ROLE_ADMIN"))))
        .andExpect(status().isOk());
    verify(stripe).refundOrder(4L);
    mvc.perform(
            post("/api/checkout/cancel?orderId=4")
                .with(
                    org.springframework.security.test.web.servlet.request
                        .SecurityMockMvcRequestPostProcessors.jwt()
                        .jwt(j -> j.subject("7").claim("role", "USER"))))
        .andExpect(status().isOk());
    verify(stripe).cancelOrder(7L, 4L, false);
  }
}
