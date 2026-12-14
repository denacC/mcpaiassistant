package com.aishop.backend.service.ai.catalog;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

public record CatalogQuery(
    String keyword,
    String category,
    BigDecimal minPrice,
    BigDecimal maxPrice,
    boolean cheapest,
    boolean mostExpensive,
    boolean descending,
    List<String> reservedCategories,
    Map<String, BigDecimal> reservedLimits) {

  public CatalogQuery {
    reservedCategories = reservedCategories == null ? List.of() : List.copyOf(reservedCategories);
    reservedLimits = reservedLimits == null ? Map.of() : Map.copyOf(reservedLimits);
  }

  public static final int LIST_LIMIT = 20;

  public boolean budgetPlan() {
    return !reservedCategories.isEmpty() && category != null && maxPrice != null;
  }

  public boolean singleExtreme() {
    return cheapest || mostExpensive;
  }

  public int limit() {
    return singleExtreme() ? 1 : LIST_LIMIT;
  }
}
