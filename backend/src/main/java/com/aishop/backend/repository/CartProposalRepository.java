package com.aishop.backend.repository;

import com.aishop.backend.entity.CartProposal;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CartProposalRepository extends JpaRepository<CartProposal, String> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select p from CartProposal p where p.actionId = :actionId")
  Optional<CartProposal> findForDecision(@Param("actionId") String actionId);

  @Query(
      "select p from CartProposal p where p.userId = :userId and p.requestId = :requestId"
          + " and p.status = com.aishop.backend.entity.CartProposal.Status.PENDING"
          + " and p.expiresAt > :now order by p.createdAt, p.actionId")
  List<CartProposal> findPendingForRequest(
      @Param("userId") Long userId,
      @Param("requestId") String requestId,
      @Param("now") LocalDateTime now);

  @Query(
      "select count(p) > 0 from CartProposal p where p.actionId = :actionId"
          + " and p.userId = :userId"
          + " and p.status = com.aishop.backend.entity.CartProposal.Status.PENDING"
          + " and p.expiresAt > :now")
  boolean isPending(
      @Param("userId") Long userId,
      @Param("actionId") String actionId,
      @Param("now") LocalDateTime now);

  @Modifying(flushAutomatically = true, clearAutomatically = true)
  @Query(
      "update CartProposal p set p.status = com.aishop.backend.entity.CartProposal.Status.REVOKED,"
          + " p.decidedAt = :now where p.actionId = :actionId and p.userId = :userId"
          + " and p.status = com.aishop.backend.entity.CartProposal.Status.PENDING")
  int revoke(
      @Param("userId") Long userId,
      @Param("actionId") String actionId,
      @Param("now") LocalDateTime now);
}
