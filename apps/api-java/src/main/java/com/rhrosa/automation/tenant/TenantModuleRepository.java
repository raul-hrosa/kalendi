package com.rhrosa.automation.tenant;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TenantModuleRepository extends JpaRepository<TenantModule, TenantModule.Key> {

	/** Todos os módulos que a empresa tem linha para, ligados ou não. */
	@Query("select m from TenantModule m where m.id.tenantId = :tenantId")
	List<TenantModule> findOf(@Param("tenantId") UUID tenantId);

	@Query("select m from TenantModule m where m.id.tenantId = :tenantId and m.id.moduleKey = :key")
	java.util.Optional<TenantModule> findOne(@Param("tenantId") UUID tenantId, @Param("key") String key);

	@Query("select m from TenantModule m where m.id.tenantId = :tenantId and m.enabled = true order by m.sortOrder")
	List<TenantModule> findEnabled(@Param("tenantId") UUID tenantId);
}
