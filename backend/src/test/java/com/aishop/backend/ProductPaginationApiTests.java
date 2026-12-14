package com.aishop.backend;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.aishop.backend.entity.Category;
import com.aishop.backend.entity.Product;
import com.aishop.backend.repository.CategoryRepository;
import com.aishop.backend.repository.ProductRepository;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ProductPaginationApiTests {

  @Autowired MockMvc mvc;
  @Autowired CategoryRepository categories;
  @Autowired ProductRepository products;

  Category laptops;
  Category phones;

  @BeforeEach
  void seed() {
    products.deleteAll();
    laptops = category("Laptops");
    phones = category("Phones");

    for (int i = 1; i <= 5; i++) {
      product(laptops, "Laptop " + i, "Fast machine " + i, i * 100, i == 5 ? 0 : 10);
    }
    for (int i = 1; i <= 3; i++) {
      product(phones, "Phone " + i, "Pocket device " + i, 50 * i, 10);
    }
  }

  @Test
  void returnsRequestedPageWithPagingHeaders() throws Exception {
    mvc.perform(get("/api/products").param("page", "1").param("size", "3"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(3)))
        .andExpect(header().string("X-Total-Count", "8"))
        .andExpect(header().string("X-Total-Pages", "3"))
        .andExpect(header().string("X-Page", "1"))
        .andExpect(header().string("X-Page-Size", "3"))
        .andExpect(header().string("Link", containsString("rel=\"prev\"")))
        .andExpect(header().string("Link", containsString("rel=\"next\"")));
  }

  @Test
  void lastPageHasNoNextLink() throws Exception {
    mvc.perform(get("/api/products").param("page", "2").param("size", "3"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(2)))
        .andExpect(header().string("Link", containsString("rel=\"prev\"")))
        .andExpect(result -> {
          String link = result.getResponse().getHeader("Link");
          org.junit.jupiter.api.Assertions.assertFalse(link.contains("rel=\"next\""));
        });
  }

  @Test
  void pageBeyondTheEndIsEmptyButKeepsTotals() throws Exception {
    mvc.perform(get("/api/products").param("page", "9").param("size", "3"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$", hasSize(0)))
        .andExpect(header().string("X-Total-Count", "8"));
  }

  @Test
  void filtersByKeyword() throws Exception {
    mvc.perform(get("/api/products").param("q", "phone"))
        .andExpect(jsonPath("$", hasSize(3)))
        .andExpect(header().string("X-Total-Count", "3"));
  }

  @Test
  void filtersByCategory() throws Exception {
    mvc.perform(get("/api/products").param("categoryId", laptops.getId().toString()))
        .andExpect(jsonPath("$", hasSize(5)))
        .andExpect(jsonPath("$[0].categoryName").value("Laptops"));
  }

  @Test
  void filtersByPriceRangeInclusively() throws Exception {

    mvc.perform(get("/api/products").param("minPrice", "100").param("maxPrice", "300"))
        .andExpect(jsonPath("$", hasSize(5)))
        .andExpect(header().string("X-Total-Count", "5"));
  }

  @Test
  void availableOnlyHidesSoldOutProducts() throws Exception {
    mvc.perform(get("/api/products").param("availableOnly", "true"))
        .andExpect(jsonPath("$", hasSize(7)));
    mvc.perform(get("/api/products").param("availableOnly", "false"))
        .andExpect(jsonPath("$", hasSize(8)));
  }

  @Test
  void combinesFilters() throws Exception {
    mvc.perform(
            get("/api/products")
                .param("q", "laptop")
                .param("maxPrice", "400")
                .param("availableOnly", "true")
                .param("size", "2"))
        .andExpect(jsonPath("$", hasSize(2)))
        .andExpect(header().string("X-Total-Count", "4"))
        .andExpect(header().string("X-Total-Pages", "2"));
  }

  @Test
  void pageSizeIsCappedAtConfiguredMaximum() throws Exception {
    mvc.perform(get("/api/products").param("size", "100000"))
        .andExpect(status().isOk())
        .andExpect(header().string("X-Page-Size", "100"));
  }

  @Test
  void defaultPageSizeIsTheMaximum() throws Exception {
    mvc.perform(get("/api/products")).andExpect(header().string("X-Page-Size", "100"));
  }

  @Test
  void rejectsNegativePriceFilter() throws Exception {
    mvc.perform(get("/api/products").param("minPrice", "-1")).andExpect(status().isBadRequest());
  }

  private Category category(String name) {
    Category category = new Category();
    category.setName(name);
    return categories.save(category);
  }

  private void product(Category category, String name, String description, int price, int stock) {
    Product product = new Product();
    product.setCategory(category);
    product.setName(name);
    product.setDescription(description);
    product.setPrice(BigDecimal.valueOf(price));
    product.setStock(stock);
    products.save(product);
  }
}
