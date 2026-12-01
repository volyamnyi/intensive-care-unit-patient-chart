package com.superhumans.prosthesismanufacturing.repository;

import com.superhumans.prosthesismanufacturing.entity.DelegationItem;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface DelegationItemRepository extends JpaRepository<DelegationItem, UUID> {

    List<DelegationItem> findByRequestId(UUID requestId);

    List<DelegationItem> findByRequestIdOrderByInstanceIdAsc(UUID requestId);

    List<DelegationItem> findByRequestIdIn(java.util.Collection<UUID> requestIds);

    boolean existsByInstanceIdAndPendingTrue(UUID instanceId);

    List<DelegationItem> findByInstanceIdAndPendingTrue(UUID instanceId);
}