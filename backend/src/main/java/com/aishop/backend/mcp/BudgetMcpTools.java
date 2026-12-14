package com.aishop.backend.mcp;

import com.aishop.backend.entity.Category;
import com.aishop.backend.entity.Product;
import com.aishop.backend.repository.CategoryRepository;
import com.aishop.backend.repository.ProductRepository;
import com.aishop.backend.specification.ProductSpecification;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Slf4j
@Component
public class BudgetMcpTools {

  static final int MAX_OPTIONS = 5;
  static final int MAX_RESERVED_CATEGORIES = 4;

  private final ProductRepository productRepository;
  private final CategoryRepository categoryRepository;

  public BudgetMcpTools(
      ProductRepository productRepository, CategoryRepository categoryRepository) {
    this.productRepository = productRepository;
    this.categoryRepository = categoryRepository;
  }

  public enum Status {
    OK,
    BUDGET_TOO_LOW,
    RESERVED_UNAVAILABLE,
    NO_MAIN_PRODUCT
  }

  public record PlannedProduct(
      Long id, String name, BigDecimal price, String currency, Long categoryId, String category) {}

  public record BudgetPlan(
      Status status,
      BigDecimal budget,
      String mainCategory,
      BigDecimal maxForMain,
      List<PlannedProduct> mainOptions,
      List<PlannedProduct> reserved,
      List<String> unavailableReservedCategories,
      BigDecimal total,
      BigDecimal remaining,
      String currency) {}

  public record ReservedCategory(
      @JsonPropertyDescription("Category ID of the product type") Long categoryId,
      @JsonPropertyDescription("Optional maximum price in BAM for this product type")
          @Nullable BigDecimal maxPrice) {}

  @McpTool(
      name = "planPurchaseWithinBudget",
      description =
          """
          Plan a purchase within a total budget in BAM (KM), using live catalog prices
          and only products that are in stock.

          Use it when the customer wants one main product and also other product
          types within the same total budget, for example: "I have 2000 KM, which is
          the most expensive laptop I can buy and still afford headphones?" or
          "I have 2000 KM for a laptop and headphones, headphones up to 100 KM".

          reserved lists the other product types: categoryId and an optional maxPrice
          when the customer gave a separate limit for that type.
          The cheapest fitting product of every reserved type is set aside first and
          the main category is searched up to the remaining amount.
          preference MOST_EXPENSIVE (default) or CHEAPEST orders the main products.
          reservedPreference MOST_EXPENSIVE spends the money left after the main
          product on the best reserved products that still fit; CHEAPEST keeps the
          cheapest ones. It defaults to preference.

          Returns status OK, BUDGET_TOO_LOW, RESERVED_UNAVAILABLE or NO_MAIN_PRODUCT,
          the main options, the chosen reserved products, the total of the first
          option plus the reserved products, and the amount left over.
          Never compute these sums yourself; report the returned numbers.
          """,
      annotations =
          @McpTool.McpAnnotations(
              readOnlyHint = true,
              destructiveHint = false,
              idempotentHint = true,
              openWorldHint = false))
  @Transactional(readOnly = true)
  public BudgetPlan planPurchaseWithinBudget(
      @McpToolParam(description = "Total budget in BAM, greater than 0", required = true)
          BigDecimal budget,
      @McpToolParam(description = "Category ID of the main product", required = true)
          Long mainCategoryId,
      @McpToolParam(
              description =
                  "Other product types to afford (1 to 4): categoryId and optional maxPrice"
                      + " in BAM",
              required = true)
          List<ReservedCategory> reserved,
      @McpToolParam(description = "MOST_EXPENSIVE (default) or CHEAPEST", required = false)
          String preference,
      @McpToolParam(
              description = "MOST_EXPENSIVE or CHEAPEST for reserved products",
              required = false)
          String reservedPreference,
      @McpToolParam(description = "Number of main options, 1 to 5 (default 1)", required = false)
          Integer limit) {

    if (budget == null || budget.signum() <= 0) {
      throw new IllegalArgumentException("Budget must be greater than 0");
    }
    Category main = category(mainCategoryId);
    List<ReservedCategory> wanted = distinct(reserved);
    if (wanted.size() > MAX_RESERVED_CATEGORIES) {
      throw new IllegalArgumentException("At most 4 reserved categories are supported");
    }
    for (ReservedCategory item : wanted) {
      if (item.categoryId() != null && item.categoryId().equals(main.getId())) {
        throw new IllegalArgumentException("Main category cannot also be reserved");
      }
      if (item.maxPrice() != null && item.maxPrice().signum() <= 0) {
        throw new IllegalArgumentException("Reserved maximum price must be greater than 0");
      }
    }
    boolean cheapestFirst = parsePreference(preference, false);
    boolean cheapestReserved = parsePreference(reservedPreference, cheapestFirst);
    int size = limit == null ? 1 : limit;
    if (size < 1 || size > MAX_OPTIONS) {
      throw new IllegalArgumentException("Limit must be 1 to 5");
    }

    log.debug(
        "MCP planPurchaseWithinBudget called: budget={}, mainCategoryId={}, reserved={},"
            + " cheapestFirst={}, cheapestReserved={}, limit={}",
        budget,
        main.getId(),
        wanted,
        cheapestFirst,
        cheapestReserved,
        size);

    List<Category> reservedCategories = new ArrayList<>();
    List<PlannedProduct> chosen = new ArrayList<>();
    List<String> unavailable = new ArrayList<>();
    BigDecimal reservedTotal = BigDecimal.ZERO;
    for (ReservedCategory item : wanted) {
      Category category = category(item.categoryId());
      reservedCategories.add(category);
      List<Product> cheapest = available(category.getId(), item.maxPrice(), Sort.Direction.ASC, 1);
      if (cheapest.isEmpty()) {
        unavailable.add(category.getName());
      } else {
        Product product = cheapest.getFirst();
        chosen.add(planned(product, category));
        reservedTotal = reservedTotal.add(product.getPrice());
      }
    }

    if (!unavailable.isEmpty()) {
      return plan(Status.RESERVED_UNAVAILABLE, budget, main, null, List.of(), chosen, unavailable);
    }

    BigDecimal maxForMain = budget.subtract(reservedTotal);
    if (maxForMain.signum() <= 0) {
      return plan(Status.BUDGET_TOO_LOW, budget, main, maxForMain, List.of(), chosen, unavailable);
    }

    List<PlannedProduct> options =
        available(
                main.getId(),
                maxForMain,
                cheapestFirst ? Sort.Direction.ASC : Sort.Direction.DESC,
                size)
            .stream()
            .map(product -> planned(product, main))
            .toList();

    if (!options.isEmpty() && !cheapestReserved && size == 1) {
      BigDecimal leftover = maxForMain.subtract(options.getFirst().price());
      for (int i = 0; i < chosen.size(); i++) {
        PlannedProduct current = chosen.get(i);
        BigDecimal cap = current.price().add(leftover);
        BigDecimal limitForType = wanted.get(i).maxPrice();
        if (limitForType != null && limitForType.compareTo(cap) < 0) {
          cap = limitForType;
        }
        List<Product> best = available(current.categoryId(), cap, Sort.Direction.DESC, 1);
        if (!best.isEmpty() && best.getFirst().getPrice().compareTo(current.price()) > 0) {
          PlannedProduct upgrade = planned(best.getFirst(), reservedCategories.get(i));
          leftover = leftover.subtract(upgrade.price().subtract(current.price()));
          chosen.set(i, upgrade);
        }
      }
    }

    return plan(
        options.isEmpty() ? Status.NO_MAIN_PRODUCT : Status.OK,
        budget,
        main,
        maxForMain,
        options,
        chosen,
        unavailable);
  }

  private static List<ReservedCategory> distinct(List<ReservedCategory> reserved) {
    if (reserved == null || reserved.isEmpty()) {
      throw new IllegalArgumentException("At least one reserved category is required");
    }
    Map<Long, ReservedCategory> byCategory = new LinkedHashMap<>();
    for (ReservedCategory item : reserved) {
      if (item == null || item.categoryId() == null || item.categoryId() <= 0) {
        throw new IllegalArgumentException("Invalid category ID");
      }
      byCategory.merge(
          item.categoryId(),
          item,
          (first, second) ->
              first.maxPrice() == null
                      || (second.maxPrice() != null
                          && second.maxPrice().compareTo(first.maxPrice()) < 0)
                  ? second
                  : first);
    }
    return List.copyOf(byCategory.values());
  }

  private static BudgetPlan plan(
      Status status,
      BigDecimal budget,
      Category main,
      BigDecimal maxForMain,
      List<PlannedProduct> options,
      List<PlannedProduct> reserved,
      List<String> unavailable) {
    BigDecimal total = null;
    BigDecimal remaining = null;
    if (status == Status.OK) {
      total = options.getFirst().price();
      for (PlannedProduct product : reserved) total = total.add(product.price());
      remaining = budget.subtract(total);
    }
    return new BudgetPlan(
        status,
        budget,
        main.getName(),
        maxForMain,
        options,
        List.copyOf(reserved),
        List.copyOf(unavailable),
        total,
        remaining,
        "BAM");
  }

  private List<Product> available(
      Long categoryId, BigDecimal maxPrice, Sort.Direction direction, int size) {
    var page = PageRequest.of(0, size, Sort.by(direction, "price").and(Sort.by("id")));
    return productRepository
        .findAll(ProductSpecification.search(null, null, maxPrice, categoryId, true), page)
        .getContent();
  }

  private Category category(Long id) {
    if (id == null || id <= 0) {
      throw new IllegalArgumentException("Invalid category ID");
    }
    return categoryRepository
        .findById(id)
        .orElseThrow(() -> new IllegalArgumentException("Category not found: " + id));
  }

  private static boolean parsePreference(String preference, boolean fallback) {
    if (preference == null || preference.isBlank()) {
      return fallback;
    }
    return switch (preference.strip().toUpperCase(Locale.ROOT)) {
      case "MOST_EXPENSIVE" -> false;
      case "CHEAPEST" -> true;
      default ->
          throw new IllegalArgumentException("Preference must be MOST_EXPENSIVE or CHEAPEST");
    };
  }

  private static PlannedProduct planned(Product product, Category category) {
    return new PlannedProduct(
        product.getId(),
        product.getName(),
        product.getPrice(),
        "BAM",
        category.getId(),
        category.getName());
  }
}
