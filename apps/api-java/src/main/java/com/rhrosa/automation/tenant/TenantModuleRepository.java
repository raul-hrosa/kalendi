package com.rhrosa.automation.tenant;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TenantModuleRepository extends JpaRepository<TenantModule, TenantModule.Key> {

	@Query("select m from TenantModule m where m.id.tenantId = :tenantId and m.enabled = true order by m.sortOrder")
	List<TenantModule> findEnabled(@Param("tenantId") UUID tenantId);
}
