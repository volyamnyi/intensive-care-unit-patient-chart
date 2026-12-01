package com.superhumans.prosthesismanufacturing.repository;

import com.superhumans.prosthesismanufacturing.entity.DelegationRequest;
import com.superhumans.prosthesismanufacturing.entity.DelegationRequestStatus;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface DelegationRequestRepository extends JpaRepository<DelegationRequest, UUID> {

    Optional<DelegationRequest> findByInitiatorUserIdAndRequestKey(Long initiatorUserId, UUID requestKey);

    Page<DelegationRequest> findByInitiatorUserId(Long initiatorUserId, Pageable pageable);

    Page<DelegationRequest> findByInitiatorUserIdAndStatus(
            Long initiatorUserId, DelegationRequestStatus status, Pageable pageable);

    Page<DelegationRequest> findByRecipientUserId(Long recipientUserId, Pageable pageable);

    Page<DelegationRequest> findByRecipientUserIdAndStatus(
            Long recipientUserId, DelegationRequestStatus status, Pageable pageable);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from DelegationRequest r where r.id = :id")
    Optional<DelegationRequest> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Serializes concurrent creates that carry the same idempotency key.
     * The lock is transaction-scoped, so PostgreSQL releases it on commit/rollback.
     */
    @Query(value = "select pg_advisory_xact_lock(hashtextextended(:key, 0))", nativeQuery = true)
    void lockRequestKey(@Param("key") String key);

    List<DelegationRequest> findByStatusAndExpiresAtBefore(
            DelegationRequestStatus status, Instant cutoff);
}