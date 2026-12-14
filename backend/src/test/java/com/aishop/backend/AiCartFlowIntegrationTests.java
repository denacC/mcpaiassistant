package com.aishop.backend;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mssqlserver.MSSQLServerContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT)
@ActiveProfiles("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AiCartFlowIntegrationTests {

  static final String PRODUCT = "Lenovo ThinkPad E14 Gen 5";
  static final String PHONE = "+387 61 555 123";
  static final String ADDRESS = "Ferhadija 12";
  static final String EMAIL = "amra.private@example.test";
  static final int PORT = freePort();

  @Container @ServiceConnection
  static final MSSQLServerContainer SQL_SERVER =
      new MSSQLServerContainer("mcr.microsoft.com/mssql/server:2022-latest").acceptLicense();

  @DynamicPropertySource
  static void properties(DynamicPropertyRegistry registry) {
    registry.add("server.port", () -> PORT);
    registry.add("app.mcp.base-url", () -> "http://localhost:" + PORT);
    registry.add("app.mcp.internal-token", () -> "integration-internal-token");
    registry.add("app.jwt.secret", () -> "aW50ZWdyYXRpb24tdGVzdC1qd3Qtc2VjcmV0LWtleS0zMmI=");
    registry.add("spring.ai.model.chat", () -> "ollama");
    registry.add("spring.ai.ollama.chat.model", () -> "simulated");
    registry.add("stripe.api.key", () -> "sk_test_dummy");
    registry.add("stripe.webhook.secret", () -> "whsec_test_dummy");
    registry.add("app.frontend.url", () -> "http://localhost:5173");
  }

  @TestConfiguration
  static class SimulatedModelConfig {
    @Bean
    @Primary
    SimulatedChatModel simulatedChatModel() {
      return new SimulatedChatModel();
    }
  }

  static final class SimulatedChatModel implements ChatModel {
    final List<String> contextSeenByModel = new CopyOnWriteArrayList<>();
    final List<String> userMessages = new CopyOnWriteArrayList<>();

    @Override
    public ChatResponse call(Prompt prompt) {
      String user =
          prompt.getInstructions().stream()
              .filter(UserMessage.class::isInstance)
              .reduce((first, second) -> second)
              .map(message -> message.getText())
              .orElse("");
      userMessages.add(user);
      String reply = "Simulirani model nema odgovor.";
      if (prompt.getOptions() instanceof ToolCallingChatOptions options
          && user.toLowerCase().contains("narud")) {
        ToolCallback orders =
            options.getToolCallbacks().stream()
                .filter(tool -> tool.getToolDefinition().name().equals("getMyOrders"))
                .findFirst()
                .orElseThrow();
        String result = orders.call("{}");
        contextSeenByModel.add(result);
        reply = "Imate narudžbe na čekanju.";
      }
      return new ChatResponse(List.of(new Generation(new AssistantMessage(reply))));
    }

    @Override
    public ChatOptions getOptions() {
      return ToolCallingChatOptions.builder().build();
    }
  }

  @Autowired JdbcTemplate db;
  @Autowired SimulatedChatModel model;

  final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
  final ObjectMapper json = new ObjectMapper();
  String token;
  long productId;

  @BeforeAll
  void seed() throws Exception {
    Long laptops =
        db.queryForObject("SELECT id FROM dbo.categories WHERE name = N'Laptopi'", Long.class);
    productId =
        db.queryForObject(
            "INSERT INTO dbo.products(category_id,name,description,price,stock) OUTPUT INSERTED.id VALUES (?,?,?,?,?)",
            Long.class,
            laptops,
            PRODUCT,
            "Poslovni laptop od 14 inča.",
            1499,
            10);
    db.update(
        "INSERT INTO dbo.products(category_id,name,description,price,stock) SELECT id, N'JBL Tune 500', N'Žičane slušalice.', 49, 6 FROM dbo.categories WHERE name = N'Slušalice'");
    db.update(
        "INSERT INTO dbo.products(category_id,name,description,price,stock) SELECT id, N'Sony WH-CH520', N'Bežične slušalice.', 99, 4 FROM dbo.categories WHERE name = N'Slušalice'");
    var registered =
        send(
            "POST",
            "/api/auth/register",
            null,
            "{\"firstName\":\"Amra\",\"lastName\":\"Kovač\",\"email\":\"amra@example.test\",\"password\":\"Lozinka123!\"}",
            null);
    assertEquals(201, registered.statusCode(), registered.body());
    token = json.readTree(registered.body()).path("accessToken").asText();
  }

  @BeforeEach
  void emptyCart() {
    db.update(
        "DELETE ci FROM dbo.cart_items ci JOIN dbo.shopping_carts sc ON sc.id = ci.cart_id JOIN dbo.users u ON u.id = sc.user_id WHERE u.email = ?",
        "amra@example.test");
  }

  @Test
  void searchProposalConfirmationAndOrderLookupGoThroughRealMcpAndSqlServer() throws Exception {
    long conversation =
        json.readTree(post("/api/ai/conversations", "", null).body()).path("id").asLong();
    String chatPath = "/api/ai/conversations/" + conversation + "/chat";

    var search = post(chatPath, chat("Imate li Lenovo ThinkPad laptop?"), UUID.randomUUID());
    assertEquals(200, search.statusCode(), search.body());
    JsonNode searchReply = json.readTree(search.body());
    assertTrue(searchReply.path("reply").asText().contains(PRODUCT), search.body());
    assertTrue(
        searchReply.path("pendingActions").isEmpty()
            || searchReply.path("pendingActions").isNull());

    UUID addKey = UUID.randomUUID();
    var proposal = post(chatPath, chat("Dodaj " + PRODUCT + " u korpu"), addKey);
    assertEquals(200, proposal.statusCode(), proposal.body());
    JsonNode action = json.readTree(proposal.body()).path("pendingAction");
    String actionId = action.path("actionId").asText();
    assertFalse(actionId.isBlank(), proposal.body());
    assertEquals(productId, action.path("productId").asLong());
    assertEquals(0, cartItems().size(), "A proposal must not change the cart");
    assertEquals("PENDING", proposalStatus(actionId));

    var retried = post(chatPath, chat("Dodaj " + PRODUCT + " u korpu"), addKey);
    assertEquals(
        proposal.body(), retried.body(), "A retried chat request returns the saved answer");
    assertEquals(
        1, proposalCount(), "A retried chat request must not create a second pending proposal");

    var confirmed = post("/api/ai/cart-actions/" + actionId + "/confirm", "", null);
    assertEquals(200, confirmed.statusCode(), confirmed.body());
    assertCartHoldsOneLaptop();
    assertEquals("CONFIRMED", proposalStatus(actionId));

    var repeated = post("/api/ai/cart-actions/" + actionId + "/confirm", "", null);
    assertEquals(200, repeated.statusCode(), repeated.body());
    assertCartHoldsOneLaptop();

    var order =
        post(
            "/api/orders",
            "{\"firstName\":\"Amra\",\"lastName\":\"Kovač\",\"email\":\""
                + EMAIL
                + "\",\"address\":\""
                + ADDRESS
                + "\",\"city\":\"Sarajevo\",\"postalCode\":\"71000\",\"phone\":\""
                + PHONE
                + "\"}",
            null);
    assertEquals(201, order.statusCode(), order.body());
    long orderId = json.readTree(order.body()).path("id").asLong();

    var orders = post(chatPath, chat("Gdje su moje narudžbe?"), UUID.randomUUID());
    assertEquals(200, orders.statusCode(), orders.body());
    assertEquals(
        1, model.contextSeenByModel.size(), "The model must have called getMyOrders over MCP");
    String seen = model.contextSeenByModel.getFirst();
    assertTrue(seen.contains(String.valueOf(orderId)), seen);
    assertTrue(seen.contains("PENDING"), seen);
    for (String secret : List.of(PHONE, ADDRESS, EMAIL, "Sarajevo", "71000")) {
      assertFalse(seen.contains(secret), "Order context leaked " + secret + ": " + seen);
    }
    assertTrue(
        model.userMessages.stream().noneMatch(message -> message.contains("ThinkPad")),
        "Catalog search and cart proposals are answered without the language model");
  }

  @Test
  void budgetQuestionIsPlannedByTheMcpToolFromLiveSqlServerPrices() throws Exception {
    long conversation =
        json.readTree(post("/api/ai/conversations", "", null).body()).path("id").asLong();
    String question =
        "Imam 1600KM. Koji je najskuplji laptop koji mogu kupiti a da mi ostane para i za"
            + " slušalice?";

    var response =
        post("/api/ai/conversations/" + conversation + "/chat", chat(question), UUID.randomUUID());

    assertEquals(200, response.statusCode(), response.body());
    String reply = json.readTree(response.body()).path("reply").asText();
    assertTrue(reply.contains(PRODUCT + " po cijeni od 1.499,00 KM"), reply);
    assertTrue(reply.contains("Sony WH-CH520 (99,00 KM)"), reply);
    assertTrue(reply.contains("Ukupno: 1.598,00 KM, a ostaje vam 2,00 KM."), reply);
    assertFalse(model.userMessages.contains(question));
  }

  @Test
  void priceQuestionAfterCartNegationUsesCatalogWithoutModelOrProposal() throws Exception {
    long conversation =
        json.readTree(post("/api/ai/conversations", "", null).body()).path("id").asLong();
    String question = "Nemoj ništa dodavati u korpu, samo me zanima cijena ThinkPada";
    int proposalsBefore = proposalCount();

    var response =
        post("/api/ai/conversations/" + conversation + "/chat", chat(question), UUID.randomUUID());

    assertEquals(200, response.statusCode(), response.body());
    var body = json.readTree(response.body());
    String reply = body.path("reply").asText();
    assertTrue(reply.contains(PRODUCT), reply);
    assertTrue(reply.contains("1.499,00 KM"), reply);
    assertTrue(body.path("pendingActions").isEmpty(), response.body());
    assertEquals(proposalsBefore, proposalCount());
    assertTrue(cartItems().isEmpty());
    assertFalse(model.userMessages.contains(question));
  }

  @Test
  void concurrentConfirmationsOverHttpApplyTheProposalOnce() throws Exception {
    long conversation =
        json.readTree(post("/api/ai/conversations", "", null).body()).path("id").asLong();
    var proposal =
        post(
            "/api/ai/conversations/" + conversation + "/chat",
            chat("Dodaj " + PRODUCT + " u korpu"),
            UUID.randomUUID());
    String actionId =
        json.readTree(proposal.body()).path("pendingAction").path("actionId").asText();
    assertFalse(actionId.isBlank(), proposal.body());

    var start = new CountDownLatch(1);
    List<Integer> statuses = new CopyOnWriteArrayList<>();
    try (var executor = Executors.newFixedThreadPool(6)) {
      var tasks =
          IntStream.range(0, 6)
              .mapToObj(i ->
                  executor.submit(() -> {
                    start.await();
                    statuses.add(
                        post("/api/ai/cart-actions/" + actionId + "/confirm", "", null)
                            .statusCode());
                    return null;
                  }))
              .toList();
      start.countDown();
      for (var task : tasks) task.get();
    }
    assertEquals(List.of(200, 200, 200, 200, 200, 200), statuses);
    assertCartHoldsOneLaptop();
  }

  private void assertCartHoldsOneLaptop() throws Exception {
    List<JsonNode> items = cartItems();
    assertEquals(1, items.size(), "Cart must hold exactly one line: " + items);
    assertEquals(productId, items.getFirst().path("productId").asLong());
    assertEquals(1, items.getFirst().path("quantity").asInt());
  }

  private List<JsonNode> cartItems() throws Exception {
    var cart = send("GET", "/api/cart", token, null, null);
    assertEquals(200, cart.statusCode(), cart.body());
    List<JsonNode> items = new ArrayList<>();
    json.readTree(cart.body()).path("items").forEach(items::add);
    return items;
  }

  private String proposalStatus(String actionId) {
    return db.queryForObject(
        "SELECT status FROM dbo.ai_cart_proposals WHERE action_id = ?", String.class, actionId);
  }

  private int proposalCount() {
    return db.queryForObject(
        "SELECT COUNT(*) FROM dbo.ai_cart_proposals WHERE status = 'PENDING'", Integer.class);
  }

  private String chat(String message) {
    return json.writeValueAsString(java.util.Map.of("message", message));
  }

  private HttpResponse<String> post(String path, String body, UUID chatRequestId)
      throws IOException, InterruptedException {
    return send("POST", path, token, body, chatRequestId);
  }

  private HttpResponse<String> send(
      String method, String path, String bearer, String body, UUID chatRequestId)
      throws IOException, InterruptedException {
    var request =
        HttpRequest.newBuilder(URI.create("http://localhost:" + PORT + path))
            .timeout(Duration.ofSeconds(60))
            .header("Content-Type", "application/json")
            .method(
                method,
                body == null
                    ? HttpRequest.BodyPublishers.noBody()
                    : HttpRequest.BodyPublishers.ofString(body));
    if (bearer != null) request.header("Authorization", "Bearer " + bearer);
    if (chatRequestId != null) request.header("X-Chat-Request-ID", chatRequestId.toString());
    return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
  }

  private static int freePort() {
    try (var socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    } catch (IOException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
