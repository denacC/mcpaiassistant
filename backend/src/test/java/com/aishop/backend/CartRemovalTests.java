package com.aishop.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aishop.backend.entity.Category;
import com.aishop.backend.entity.Product;
import com.aishop.backend.repository.CategoryRepository;
import com.aishop.backend.repository.ProductRepository;
import com.aishop.backend.service.ShoppingCartService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class CartRemovalTests {

  @Autowired ShoppingCartService carts;
  @Autowired ProductRepository products;
  @Autowired CategoryRepository categories;
  @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

  @Test
  void removedItemIsGoneFromResponseAndDatabase() {
    Category category = new Category();
    category.setName("Cat");
    category = categories.saveAndFlush(category);
    Product product = new Product();
    product.setCategory(category);
    product.setName("Laptop");
    product.setPrice(new BigDecimal("100.00"));
    product.setStock(5);
    product = products.saveAndFlush(product);
    jdbc.update(
        "insert into dbo.users (first_name,last_name,email,password_hash,role,created_at)"
            + " values ('A','B','cart-removal@test.local','x','USER',current_timestamp)");
    Long userId = jdbc.queryForObject("select id from dbo.users", Long.class);
    jdbc.update(
        "insert into dbo.shopping_carts (user_id,created_at,updated_at) values (?,current_timestamp,current_timestamp)",
        userId);
    Long cartId = jdbc.queryForObject("select id from dbo.shopping_carts", Long.class);
    jdbc.update(
        "insert into dbo.cart_items (cart_id,product_id,quantity,added_at) values (?,?,1,current_timestamp)",
        cartId,
        product.getId());
    Long itemId = jdbc.queryForObject("select id from dbo.cart_items", Long.class);

    var after = carts.removeItem(userId, itemId);
    assertTrue(after.items().isEmpty());
    assertEquals(0, after.totalItems());
    assertEquals(0, jdbc.queryForObject("select count(*) from dbo.cart_items", Integer.class));
  }
}
