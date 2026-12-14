package com.aishop.backend.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

public record ProductSearchCriteria(
    @Size(max = 100) String q,
    @Positive Long categoryId,
    @PositiveOrZero BigDecimal minPrice,
    @PositiveOrZero BigDecimal maxPrice,
    Boolean availableOnly) {}
