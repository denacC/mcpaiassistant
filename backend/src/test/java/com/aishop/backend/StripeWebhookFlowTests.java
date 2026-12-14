package com.aishop.backend;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aishop.backend.entity.*;
import com.aishop.backend.repository.OrderRepository;
import com.aishop.backend.repository.UserRepository;
import com.aishop.backend.service.StripeGateway;
import com.stripe.Stripe;
import com.stripe.model.checkout.Session;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StripeWebhookFlowTests {

  private static final String SECRET = "whsec_test_dummy";
  private static final String SESSION_ID = "cs_test_e2e";

  @Autowired MockMvc mvc;
  @Autowired JdbcTemplate jdbc;
  @Autowired UserRepository users;
  @Autowired OrderRepository orders;
  @MockitoBean StripeGateway gateway;

  private Long orderId;

  @BeforeEach
  void createOrder() {
    jdbc.execute("ALTER TABLE dbo.users ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP");
    jdbc.execute("ALTER TABLE dbo.orders ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP");
    User user = new User();
    user.setFirstName("Test");
    user.setLastName("Kupac");
    user.setEmail("webhook-" + UUID.randomUUID() + "@local.test");
    user.setPasswordHash("hash");
    user.setRole(Role.USER);
    user = users.save(user);

    Order order = new Order();
    order.setUser(user);
    order.setStatus(OrderStatus.PENDING);
    order.setTotalAmount(new BigDecimal("649.99"));
    order.setStripeSessionId(SESSION_ID + "_" + UUID.randomUUID());
    order.setPaymentAmountMinor(64999L);
    order.setPaymentCurrency("bam");
    orderId = orders.save(order).getId();
  }

  private Order reload() {
    return orders.findById(orderId).orElseThrow();
  }

  private Session session(String paymentStatus, Long amount) {
    Session session = new Session();
    session.setId(reload().getStripeSessionId());
    session.setStatus("complete");
    session.setPaymentStatus(paymentStatus);
    session.setCurrency("bam");
    session.setAmountTotal(amount);
    session.setMetadata(Map.of("orderId", String.valueOf(orderId)));
    return session;
  }

  private String event(String type) {
    return "{\"id\":\"evt_"
        + UUID.randomUUID()
        + "\",\"object\":\"event\",\"api_version\":\""
        + Stripe.API_VERSION
        + "\",\"type\":\""
        + type
        + "\",\"data\":{\"object\":{\"id\":\""
        + reload().getStripeSessionId()
        + "\",\"object\":\"checkout.session\"}}}";
  }

  private static String signature(String body, String secret) throws Exception {
    long time = Instant.now().getEpochSecond();
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
    String hash =
        HexFormat.of().formatHex(mac.doFinal((time + "." + body).getBytes(StandardCharsets.UTF_8)));
    return "t=" + time + ",v1=" + hash;
  }

  private int deliver(String body, String signature) throws Exception {
    return mvc.perform(
            post("/api/checkout/webhook")
                .header("Stripe-Signature", signature)
                .contentType("application/json")
                .content(body))
        .andReturn()
        .getResponse()
        .getStatus();
  }

  @Test
  void signedPaidEventConfirmsOrderAndRedeliveryIsIdempotent() throws Exception {
    when(gateway.retrieve(anyString())).thenAnswer(call -> session("paid", 64999L));
    String body = event("checkout.session.completed");

    assertEquals(204, deliver(body, signature(body, SECRET)));
    Order paid = reload();
    assertEquals(PaymentStatus.PAID, paid.getPaymentStatus());
    assertEquals(OrderStatus.CONFIRMED, paid.getStatus());
    assertNotNull(paid.getPaidAt());

    var paidAt = paid.getPaidAt();
    assertEquals(204, deliver(body, signature(body, SECRET)));
    assertEquals(paidAt, reload().getPaidAt());
  }

  @Test
  void forgedSignatureIsRejectedAndOrderStaysUnpaid() throws Exception {
    String body = event("checkout.session.completed");

    assertEquals(400, deliver(body, signature(body, "whsec_attacker")));
    assertEquals(400, deliver(body, "t=1,v1=forged"));

    verifyNoInteractions(gateway);
    assertEquals(PaymentStatus.UNPAID, reload().getPaymentStatus());
    assertEquals(OrderStatus.PENDING, reload().getStatus());
  }

  @Test
  void missingSignatureHeaderIsABadRequest() throws Exception {
    mvc.perform(post("/api/checkout/webhook").contentType("application/json").content("{}"))
        .andExpect(status().isBadRequest());
  }

  @Test
  void unpaidSessionDoesNotConfirmOrder() throws Exception {
    when(gateway.retrieve(anyString())).thenAnswer(call -> session("unpaid", 64999L));
    String body = event("checkout.session.async_payment_succeeded");

    assertEquals(204, deliver(body, signature(body, SECRET)));
    assertEquals(PaymentStatus.UNPAID, reload().getPaymentStatus());
    assertEquals(OrderStatus.PENDING, reload().getStatus());
  }

  @Test
  void amountMismatchFromStripeNeverMarksOrderPaid() throws Exception {
    when(gateway.retrieve(anyString())).thenAnswer(call -> session("paid", 1L));
    String body = event("checkout.session.completed");

    assertEquals(409, deliver(body, signature(body, SECRET)));
    assertEquals(PaymentStatus.UNPAID, reload().getPaymentStatus());
  }

  @Test
  void eventForUnknownSessionAndIrrelevantEventsAreAcknowledged() throws Exception {
    String unknown =
        event("checkout.session.completed")
            .replace(reload().getStripeSessionId(), "cs_test_unknown");
    assertEquals(204, deliver(unknown, signature(unknown, SECRET)));

    String irrelevant = event("customer.created");
    assertEquals(204, deliver(irrelevant, signature(irrelevant, SECRET)));

    verifyNoInteractions(gateway);
    assertEquals(PaymentStatus.UNPAID, reload().getPaymentStatus());
  }
}
