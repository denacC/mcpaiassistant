package com.aishop.backend.controller;

import com.aishop.backend.dto.ProductRequest;
import com.aishop.backend.dto.ProductResponse;
import com.aishop.backend.dto.ProductSearchCriteria;
import com.aishop.backend.service.ProductService;
import com.aishop.backend.web.PaginationHeaders;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Tag(name = "Catalog")
@RestController
@RequestMapping("/api/products")
public class ProductController {

  static final int DEFAULT_PAGE_SIZE = 100;

  private final ProductService productService;

  public ProductController(ProductService productService) {
    this.productService = productService;
  }

  @GetMapping
  public ResponseEntity<List<ProductResponse>> getProducts(
      @ParameterObject @Valid ProductSearchCriteria criteria,
      @ParameterObject @PageableDefault(size = DEFAULT_PAGE_SIZE, sort = "id") Pageable pageable) {
    return PaginationHeaders.ok(productService.searchProducts(criteria, pageable));
  }

  @GetMapping("/{id}")
  public ResponseEntity<ProductResponse> getProductById(@PathVariable Long id) {

    return ResponseEntity.ok(productService.getProductById(id));
  }

  @PostMapping
  public ResponseEntity<ProductResponse> createProduct(@Valid @RequestBody ProductRequest request) {

    ProductResponse product = productService.createProduct(request);

    return ResponseEntity.status(HttpStatus.CREATED).body(product);
  }

  @PutMapping("/{id}")
  public ResponseEntity<ProductResponse> updateProduct(
      @PathVariable Long id, @Valid @RequestBody ProductRequest request) {

    return ResponseEntity.ok(productService.updateProduct(id, request));
  }

  @DeleteMapping("/{id}")
  public ResponseEntity<Void> deleteProduct(@PathVariable Long id) {

    productService.deleteProduct(id);

    return ResponseEntity.noContent().build();
  }
}
