package com.aishop.backend.repository;

import com.aishop.backend.entity.CartItem;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {

  List<CartItem> findByCartId(Long cartId);

  Optional<CartItem> findByCartIdAndProductId(Long cartId, Long productId);

  Optional<CartItem> findByIdAndCartId(Long id, Long cartId);
}
