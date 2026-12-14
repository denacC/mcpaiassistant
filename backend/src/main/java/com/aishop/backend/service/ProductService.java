package com.aishop.backend.service;

import com.aishop.backend.dto.ProductRequest;
import com.aishop.backend.dto.ProductResponse;
import com.aishop.backend.dto.ProductSearchCriteria;
import com.aishop.backend.entity.Category;
import com.aishop.backend.entity.Product;
import com.aishop.backend.exception.NotFoundException;
import com.aishop.backend.repository.CategoryRepository;
import com.aishop.backend.repository.ProductRepository;
import com.aishop.backend.specification.ProductSpecification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

  private final ProductRepository productRepository;
  private final CategoryRepository categoryRepository;

  public ProductService(
      ProductRepository productRepository, CategoryRepository categoryRepository) {

    this.productRepository = productRepository;
    this.categoryRepository = categoryRepository;
  }

  @Transactional(readOnly = true)
  public Page<ProductResponse> searchProducts(ProductSearchCriteria criteria, Pageable pageable) {
    return productRepository
        .findAll(
            ProductSpecification.search(
                criteria.q(),
                criteria.minPrice(),
                criteria.maxPrice(),
                criteria.categoryId(),
                criteria.availableOnly()),
            pageable)
        .map(this::toResponse);
  }

  @Transactional(readOnly = true)
  public ProductResponse getProductById(Long id) {
    Product product = findProductById(id);
    return toResponse(product);
  }

  @Transactional
  public ProductResponse createProduct(ProductRequest request) {

    Category category = findCategoryById(request.categoryId());

    Product product = new Product();
    updateProductFields(product, request, category);

    Product savedProduct = productRepository.save(product);

    return toResponse(savedProduct);
  }

  @Transactional
  public ProductResponse updateProduct(Long id, ProductRequest request) {

    Product product = findProductById(id);
    Category category = findCategoryById(request.categoryId());

    updateProductFields(product, request, category);

    Product updatedProduct = productRepository.save(product);

    return toResponse(updatedProduct);
  }

  @Transactional
  public void deleteProduct(Long id) {
    Product product = findProductById(id);
    productRepository.delete(product);
  }

  private Product findProductById(Long id) {
    return productRepository
        .findById(id)
        .orElseThrow(() -> new NotFoundException("Product not found"));
  }

  private Category findCategoryById(Long id) {
    return categoryRepository
        .findById(id)
        .orElseThrow(() -> new NotFoundException("Category not found"));
  }

  private void updateProductFields(Product product, ProductRequest request, Category category) {

    product.setCategory(category);
    product.setName(request.name().trim());
    product.setDescription(request.description());
    product.setPrice(request.price());
    product.setStock(request.stock());
    product.setImageUrl(request.imageUrl());
  }

  private ProductResponse toResponse(Product product) {

    return new ProductResponse(
        product.getId(),
        product.getCategory().getId(),
        product.getCategory().getName(),
        product.getName(),
        product.getDescription(),
        product.getPrice(),
        product.getStock(),
        product.getImageUrl());
  }
}
