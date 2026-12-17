package com.rhrosa.automation.google;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface GoogleConnectionRepository extends JpaRepository<GoogleConnection, UUID> {

	Optional<GoogleConnection> findByTenantId(UUID tenantId);

	@Modifying
	@Query("delete from GoogleConnection g where g.tenantId = :tenantId")
	int deleteByTenantId(@Param("tenantId") UUID tenantId);

	/** Acesso recusado pelo Google: a conexão só volta quando o administrador reconectar. */
	@Modifying
	@Query("update GoogleConnection g set g.status = :status where g.tenantId = :tenantId")
	int setStatus(@Param("tenantId") UUID tenantId, @Param("status") GoogleConnectionStatus status);
}
