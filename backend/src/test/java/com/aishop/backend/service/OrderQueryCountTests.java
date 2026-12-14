package com.aishop.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aishop.backend.dto.OrderResponse;
import com.aishop.backend.dto.OrderSummaryResponse;
import com.aishop.backend.entity.Category;
import com.aishop.backend.entity.Order;
import com.aishop.backend.entity.OrderItem;
import com.aishop.backend.entity.OrderStatus;
import com.aishop.backend.entity.Product;
import com.aishop.backend.entity.ShippingAddress;
import com.aishop.backend.entity.User;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.util.List;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import tools.jackson.databind.ObjectMapper;

@DataJpaTest(
    showSql = false,
    properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@ActiveProfiles("test")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(OrderService.class)
@Sql(
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    statements = {
      "ALTER TABLE dbo.users ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP",
      "ALTER TABLE dbo.orders ALTER COLUMN created_at SET DEFAULT CURRENT_TIMESTAMP"
    })
class OrderQueryCountTests {

  private static final int ORDERS = 6;
  private static final int ITEMS_PER_ORDER = 3;

  @Autowired OrderService orderService;
  @Autowired EntityManager entityManager;

  User user;
  Statistics statistics;

  @BeforeEach
  void seed() {
    Category category = new Category();
    category.setName("Laptops");
    entityManager.persist(category);

    user = new User();
    user.setFirstName("Test");
    user.setLastName("Customer");
    user.setEmail("orders-" + System.nanoTime() + "@example.test");
    user.setPasswordHash("hash");
    entityManager.persist(user);

    for (int o = 0; o < ORDERS; o++) {
      Order order = new Order();
      order.setUser(user);
      order.setStatus(OrderStatus.PENDING);
      order.setTotalAmount(BigDecimal.TEN);
      order.setShipping(
          new ShippingAddress(
              "Amra",
              "Kovač",
              "amra.private@example.test",
              "Ferhadija 12",
              "Sarajevo",
              "71000",
              "+387 61 555 123"));
      entityManager.persist(order);

      for (int i = 0; i < ITEMS_PER_ORDER; i++) {
        Product product = new Product();
        product.setCategory(category);
        product.setName("Product " + o + "-" + i);
        product.setPrice(BigDecimal.ONE);
        product.setStock(5);
        entityManager.persist(product);

        OrderItem item = new OrderItem();
        item.setOrder(order);
        item.setProduct(product);
        item.setProductName(product.getName());
        item.setQuantity(1);
        item.setUnitPrice(BigDecimal.ONE);
        item.setSubtotal(BigDecimal.ONE);
        entityManager.persist(item);
      }
    }
    entityManager.flush();
    entityManager.clear();

    statistics =
        entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
    statistics.clear();
  }

  @Test
  void pageOfOrdersUsesConstantNumberOfQueries() {
    Page<OrderResponse> page = orderService.getAllOrders(PageRequest.of(0, 4, Sort.by("id")));

    assertEquals(4, page.getContent().size());
    assertEquals(ORDERS, page.getTotalElements());
    page.getContent().forEach(order -> assertEquals(ITEMS_PER_ORDER, order.items().size()));

    assertTrue(
        statistics.getPrepareStatementCount() <= 3,
        "Expected at most 3 statements but was " + statistics.getPrepareStatementCount());
  }

  @Test
  void orderHistoryUsesConstantNumberOfQueries() {
    List<OrderResponse> orders = orderService.getMyOrders(user.getId());

    assertEquals(ORDERS, orders.size());
    orders.forEach(order -> assertEquals(ITEMS_PER_ORDER, order.items().size()));
    assertTrue(
        statistics.getPrepareStatementCount() <= 2,
        "Expected at most 2 statements but was " + statistics.getPrepareStatementCount());
  }

  @Test
  void lastPageHasRemainingOrders() {
    Page<OrderResponse> page = orderService.getAllOrders(PageRequest.of(1, 4, Sort.by("id")));

    assertEquals(ORDERS - 4, page.getContent().size());
    assertEquals(2, page.getTotalPages());
  }

  @Test
  void orderSummariesForTheAssistantUseOneQueryAndContainNoShippingData() {
    List<OrderSummaryResponse> summaries = orderService.getMyOrderSummaries(user.getId());

    assertEquals(ORDERS, summaries.size());
    assertEquals(1, statistics.getPrepareStatementCount());
    String json = new ObjectMapper().writeValueAsString(summaries);
    for (String secret :
        List.of(
            "amra.private@example.test", "Ferhadija", "Sarajevo", "71000", "555 123", "Kovač")) {
      assertTrue(!json.contains(secret), "Order summary leaked " + secret + ": " + json);
    }
    assertTrue(json.contains("\"orderId\""));
    assertTrue(json.contains("\"status\":\"PENDING\""));
    assertTrue(json.contains("\"totalAmount\""));
  }
}
