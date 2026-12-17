package com.rhrosa.automation.billing;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionItemRepository extends JpaRepository<SubscriptionItem, UUID> {

	List<SubscriptionItem> findAllByTenantIdOrderByStartsAtAscItemKeyAsc(UUID tenantId);
}
