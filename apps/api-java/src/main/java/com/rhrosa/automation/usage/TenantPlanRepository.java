package com.rhrosa.automation.usage;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TenantPlanRepository extends JpaRepository<TenantPlan, UUID> {
}
