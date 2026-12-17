package com.rhrosa.automation.billing;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SubscriptionEventRepository extends JpaRepository<SubscriptionEvent, UUID> {

	List<SubscriptionEvent> findTop100ByTenantIdOrderByCreatedAtDesc(UUID tenantId);
}
