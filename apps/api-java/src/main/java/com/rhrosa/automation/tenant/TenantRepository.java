package com.rhrosa.automation.tenant;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import jakarta.persistence.LockModeType;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {

	boolean existsBySlug(String slug);

	java.util.Optional<Tenant> findBySlug(String slug);

	/**
	 * Trava a empresa até o fim da transação. A agenda é única por empresa: quem reserva um horário trava aqui para a
	 * checagem de conflito e a gravação serem uma coisa só, sem depender do erro da constraint do banco.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from Tenant t where t.id = :id")
	Optional<Tenant> lockById(@Param("id") UUID id);
}
