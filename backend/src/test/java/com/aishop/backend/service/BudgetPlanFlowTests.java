package com.aishop.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aishop.backend.entity.*;
import com.aishop.backend.mcp.*;
import com.aishop.backend.repository.*;
import com.aishop.backend.service.ai.catalog.CatalogQueryParser;
import io.modelcontextprotocol.client.McpSyncClient;
import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import org.junit.jupiter.api.*;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@DataJpaTest(showSql = false)
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class BudgetPlanFlowTests {
  @Autowired ProductRepository products;
  @Autowired CategoryRepository categories;
  final ObjectMapper mapper = new ObjectMapper();
  Category laptops, headphones, mice;
  JsonNode planArguments;

  @BeforeEach
  void seed() {
    laptops = category("Laptopi");
    headphones = category("Slušalice");
    mice = category("Miševi");
    category("Tastature");
    product(laptops, "Apple MacBook Pro 14 M4 Pro", "4299.00", 3);
    product(laptops, "Lenovo Legion 5", "1980.00", 2);
    product(laptops, "Dell Latitude 5440", "1899.00", 4);
    product(laptops, "Acer Aspire 5", "999.00", 5);
    product(laptops, "Sold out laptop", "1950.00", 0);
    product(headphones, "Sony WH-1000XM5", "649.00", 2);
    product(headphones, "JBL Tune 500", "49.00", 6);
    product(headphones, "Sony WH-CH520", "99.00", 3);
    product(headphones, "Sony WH-CH720N", "199.00", 3);
    product(headphones, "Sold out headphones", "10.00", 0);
    product(mice, "Logitech M90", "19.00", 9);
    products.flush();
  }

  Category category(String name) {
    var c = new Category();
    c.setName(name);
    return categories.save(c);
  }

  Product product(Category c, String name, String price, int stock) {
    var p = new Product();
    p.setCategory(c);
    p.setName(name);
    p.setPrice(new BigDecimal(price));
    p.setStock(stock);
    return products.save(p);
  }

  ToolCallback callback(String name, Function<String, Object> operation) {
    return new ToolCallback() {
      public ToolDefinition getToolDefinition() {
        return ToolDefinition.builder().name(name).description(name).inputSchema("{}").build();
      }

      public String call(String args) {
        return mapper.writeValueAsString(operation.apply(args));
      }
    };
  }

  String ask(String question) {
    planArguments = null;
    var budgetTools = new BudgetMcpTools(products, categories);
    ToolCallback plan =
        callback(
            "planPurchaseWithinBudget",
            raw -> {
              planArguments = mapper.readTree(raw);
              List<BudgetMcpTools.ReservedCategory> reserved = new ArrayList<>();
              planArguments
                  .path("reserved")
                  .forEach(item ->
                      reserved.add(
                          new BudgetMcpTools.ReservedCategory(
                              item.path("categoryId").asLong(),
                              item.has("maxPrice") ? item.path("maxPrice").decimalValue() : null)));
              return budgetTools.planPurchaseWithinBudget(
                  new BigDecimal(planArguments.path("budget").asText()),
                  planArguments.path("mainCategoryId").asLong(),
                  reserved,
                  planArguments.path("preference").asText(null),
                  planArguments.path("reservedPreference").asText(null),
                  planArguments.path("limit").asInt());
            });
    ToolCallback search =
        callback("searchProducts", raw -> fail("A budget question must not use a plain search"));
    ToolCallback cats =
        callback("getCategories", raw -> new CategoryMcpTools(categories).getCategories());
    var provider = mock(SyncMcpToolCallbackProvider.class);
    when(provider.getToolCallbacks()).thenReturn(new ToolCallback[] {search, cats, plan});
    var builder = mock(SyncMcpToolCallbackProvider.Builder.class, RETURNS_SELF);
    when(builder.build()).thenReturn(provider);
    var client = mock(McpClientService.class);
    when(client.withClient(anyString(), anyString(), any()))
        .thenAnswer(inv -> {
          Function<McpSyncClient, String> operation = inv.getArgument(2);
          return operation.apply(mock(McpSyncClient.class));
        });
    var pending = mock(PendingCartActionService.class);
    when(pending.forRequest(anyLong(), anyString())).thenReturn(List.of());
    var model = mock(ChatModel.class);
    try (var factory = mockStatic(SyncMcpToolCallbackProvider.class)) {
      factory.when(SyncMcpToolCallbackProvider::builder).thenReturn(builder);
      var chat =
          AiChatServiceFixtures.chatService(
              ChatClient.builder(model),
              client,
              pending,
              new CatalogMcpAnswerService(mapper),
              mock(CartAddMcpService.class),
              mock(CartModifyMcpService.class));
      String reply = chat.chat(question, "test-token", 1L, List.of()).reply();
      verifyNoInteractions(model);
      assertNotNull(planArguments, "Budget question must reach planPurchaseWithinBudget");
      return reply;
    }
  }

  @Test
  void mostExpensiveLaptopThenTheBestHeadphonesThatStillFit() {
    String reply =
        ask(
            "Imam 2000KM. Koji je najskuplji laptop koji mogu kupiti a da mi ostane para i za"
                + " slušalice?");

    assertTrue(reply.contains("najskuplji laptop koji možete kupiti"), reply);
    assertTrue(reply.contains("Dell Latitude 5440 po cijeni od 1.899,00 KM"), reply);
    assertTrue(
        reply.contains(
            "Najbolje slušalice koje vam staju u ostatak budžeta su Sony WH-CH520 (99,00 KM)."),
        reply);
    assertTrue(reply.contains("Ukupno: 1.998,00 KM, a ostaje vam 2,00 KM."), reply);
    assertFalse(reply.contains("Legion"), reply);
    assertFalse(reply.contains("Sold out"), reply);
    assertEquals(laptops.getId(), planArguments.path("mainCategoryId").asLong());
    assertEquals(
        headphones.getId(), planArguments.path("reserved").get(0).path("categoryId").asLong());
    assertEquals("MOST_EXPENSIVE", planArguments.path("preference").asText());
    assertEquals(0, new BigDecimal("2000").compareTo(planArguments.path("budget").decimalValue()));
  }

  @Test
  void exactCustomerWordingNamesTheHeadphonesAndTheirPrice() {
    String reply =
        ask(
            "Imam 2000KM. Koji je najskuplji laptop koji mogu kupiti a da mi ostane para i za neke"
                + " slušalice?");

    assertEquals(
        "S budžetom od 2.000,00 KM najskuplji laptop koji možete kupiti, a da vam ostane za"
            + " slušalice, je Dell Latitude 5440 po cijeni od 1.899,00 KM.\n\n"
            + "Najbolje slušalice koje vam staju u ostatak budžeta su Sony WH-CH520 (99,00 KM)."
            + "\n\nUkupno: 1.998,00 KM, a ostaje vam 2,00 KM.",
        reply);
  }

  @Test
  void separateHeadphonesBudgetIsRespected() {
    String question =
        "Imam %sKM i zelim kupiti laptop i slušalice. Za slušalice mi je budžet 100KM. Koji"
            + " Najskuplji laptop i slušalice mogu kupiti sa ovim budžetom?";

    String reply = ask(question.formatted("2000"));
    assertTrue(reply.contains("Dell Latitude 5440 po cijeni od 1.899,00 KM"), reply);
    assertTrue(
        reply.contains(
            "Najbolje slušalice do 100,00 KM koje vam staju u ostatak budžeta su Sony WH-CH520"
                + " (99,00 KM)."),
        reply);
    assertTrue(reply.contains("Ukupno: 1.998,00 KM, a ostaje vam 2,00 KM."), reply);
    assertEquals(
        0,
        new BigDecimal("100")
            .compareTo(planArguments.path("reserved").get(0).path("maxPrice").decimalValue()));

    String larger = ask(question.formatted("2300"));
    assertTrue(larger.contains("Lenovo Legion 5 po cijeni od 1.980,00 KM"), larger);
    assertTrue(larger.contains("Sony WH-CH520 (99,00 KM)"), larger);
    assertFalse(larger.contains("WH-CH720N"), larger);
    assertTrue(larger.contains("Ukupno: 2.079,00 KM, a ostaje vam 221,00 KM."), larger);
  }

  @Test
  void severalReservedCategoriesAndCheapestPreference() {
    String reply =
        ask("Imam 1100 KM, koji je najjeftiniji laptop a da mi ostane za slušalice i miša?");

    assertTrue(reply.contains("najpovoljniji laptop"), reply);
    assertTrue(reply.contains("Acer Aspire 5 po cijeni od 999,00 KM"), reply);
    assertTrue(reply.contains("JBL Tune 500 (49,00 KM)"), reply);
    assertTrue(reply.contains("najpovoljniji miš je Logitech M90 (19,00 KM)"), reply);
    assertTrue(reply.contains("Ukupno: 1.067,00 KM, a ostaje vam 33,00 KM."), reply);
    assertEquals("CHEAPEST", planArguments.path("preference").asText());
    assertEquals(2, planArguments.path("reserved").size());
  }

  @Test
  void openQuestionListsLaptopsThatStillLeaveMoneyForHeadphones() {
    String reply = ask("Imam 2000 KM, koje laptope mogu kupiti a da mi ostane za slušalice?");

    assertTrue(reply.contains("za laptop možete potrošiti do 1.951,00 KM"), reply);
    assertTrue(reply.contains("1. Dell Latitude 5440 — 1.899,00 KM"), reply);
    assertTrue(reply.contains("2. Acer Aspire 5 — 999,00 KM"), reply);
    assertFalse(reply.contains("Legion"), reply);
    assertEquals(5, planArguments.path("limit").asInt());
  }

  @Test
  void budgetThatCannotCoverTheReservedProductsOrAnyLaptop() {
    String tooLow = ask("Imam 40 KM, koji je najskuplji laptop a da mi ostane za slušalice?");
    assertTrue(tooLow.contains("Budžet od 40,00 KM nije dovoljan"), tooLow);
    assertTrue(tooLow.contains("ukupno koštaju 49,00 KM"), tooLow);

    String noLaptop = ask("Imam 900 KM, koji je najskuplji laptop a da mi ostane za slušalice?");
    assertTrue(noLaptop.contains("za laptop vam ostaje 851,00 KM"), noLaptop);
    assertTrue(noLaptop.contains("JBL Tune 500, 49,00 KM"), noLaptop);
    assertTrue(noLaptop.contains("Trenutno nemamo dostupan laptop do tog iznosa."), noLaptop);
  }

  @Test
  void reservedCategoryWithoutStockIsReported() {
    String reply = ask("Imam 2000 KM, koji je najskuplji laptop a da mi ostane za neku tastaturu?");
    assertTrue(reply.contains("nemamo dostupnih proizvoda u kategoriji Tastature"), reply);
  }

  @Test
  void parserSeparatesTheMainProductFromWhatShouldBeAffordable() {
    var query =
        CatalogQueryParser.parse(
                "Imam 2000KM. Koji je najskuplji laptop koji mogu kupiti a da mi ostane para i za"
                    + " slušalice?")
            .orElseThrow();
    assertEquals("laptop", query.category());
    assertEquals(List.of("slusalic"), query.reservedCategories());
    assertEquals(0, new BigDecimal("2000").compareTo(query.maxPrice()));
    assertTrue(query.mostExpensive());
    assertTrue(query.budgetPlan());

    var both =
        CatalogQueryParser.parse(
                "Imam 2000 KM i trebaju mi i laptop i slušalice, koji najskuplji laptop mogu"
                    + " uzeti?")
            .orElseThrow();
    assertTrue(both.budgetPlan());
    assertEquals("laptop", both.category());
    assertEquals(List.of("slusalic"), both.reservedCategories());

    var limited =
        CatalogQueryParser.parse(
                "Imam 2000KM i zelim kupiti laptop i slušalice. Za slušalice mi je budžet 100KM."
                    + " Koji Najskuplji laptop i slušalice mogu kupiti sa ovim budžetom?")
            .orElseThrow();
    assertEquals(0, new BigDecimal("2000").compareTo(limited.maxPrice()));
    assertEquals(0, new BigDecimal("100").compareTo(limited.reservedLimits().get("slusalic")));

    assertTrue(CatalogQueryParser.parse("Imate li laptope i slušalice?").isEmpty());
    assertTrue(
        CatalogQueryParser.parse("Koji je najskuplji laptop ili telefon do 2000 KM?").isEmpty());

    var plain = CatalogQueryParser.parse("Koji je najskuplji laptop do 2000 KM?").orElseThrow();
    assertFalse(plain.budgetPlan());
    assertEquals(List.of(), plain.reservedCategories());
  }

  @Test
  void toolRejectsInvalidPlans() {
    var tools = new BudgetMcpTools(products, categories);
    var budget = new BigDecimal("2000");
    var phones = List.of(new BudgetMcpTools.ReservedCategory(headphones.getId(), null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            tools.planPurchaseWithinBudget(
                budget,
                laptops.getId(),
                List.of(new BudgetMcpTools.ReservedCategory(laptops.getId(), null)),
                null,
                null,
                null));
    assertThrows(
        IllegalArgumentException.class,
        () -> tools.planPurchaseWithinBudget(budget, laptops.getId(), List.of(), null, null, null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            tools.planPurchaseWithinBudget(
                BigDecimal.ZERO, laptops.getId(), phones, null, null, null));
    assertThrows(
        IllegalArgumentException.class,
        () -> tools.planPurchaseWithinBudget(budget, laptops.getId(), phones, "BEST", null, null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            tools.planPurchaseWithinBudget(
                budget,
                laptops.getId(),
                List.of(new BudgetMcpTools.ReservedCategory(headphones.getId(), BigDecimal.ZERO)),
                null,
                null,
                null));

    var cheapestReserved =
        tools.planPurchaseWithinBudget(budget, laptops.getId(), phones, null, "CHEAPEST", 1);
    assertEquals(BudgetMcpTools.Status.OK, cheapestReserved.status());
    assertEquals("JBL Tune 500", cheapestReserved.reserved().getFirst().name());
    assertEquals(0, new BigDecimal("52.00").compareTo(cheapestReserved.remaining()));

    var duplicate =
        tools.planPurchaseWithinBudget(
            budget,
            laptops.getId(),
            List.of(
                new BudgetMcpTools.ReservedCategory(headphones.getId(), null),
                new BudgetMcpTools.ReservedCategory(headphones.getId(), new BigDecimal("60"))),
            null,
            null,
            1);
    assertEquals(1, duplicate.reserved().size());
    assertEquals("JBL Tune 500", duplicate.reserved().getFirst().name());

    var tooStrict =
        tools.planPurchaseWithinBudget(
            budget,
            laptops.getId(),
            List.of(new BudgetMcpTools.ReservedCategory(headphones.getId(), new BigDecimal("40"))),
            null,
            null,
            1);
    assertEquals(BudgetMcpTools.Status.RESERVED_UNAVAILABLE, tooStrict.status());
  }
}
