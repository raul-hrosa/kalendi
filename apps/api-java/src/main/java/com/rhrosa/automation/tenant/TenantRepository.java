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
	 * A lista do console: sem filtro de status, as arquivadas ficam ocultas. Busca literal por nome (sem diferenciar
	 * maiúsculas) ou endereço.
	 */
	@Query("select t from Tenant t where (:byStatus = false or t.status = :status) "
			+ "and (:hideArchived = false or t.status <> :archived) "
			+ "and (:searching = false or lower(t.name) like :pattern escape '!' or t.slug like :pattern escape '!') "
			+ "order by t.name asc")
	java.util.List<Tenant> search(@Param("byStatus") boolean byStatus, @Param("status") Tenant.Status status,
			@Param("hideArchived") boolean hideArchived, @Param("archived") Tenant.Status archived,
			@Param("searching") boolean searching, @Param("pattern") String pattern);

	/**
	 * Trava a empresa até o fim da transação. A agenda é única por empresa: quem reserva um horário trava aqui para a
	 * checagem de conflito e a gravação serem uma coisa só, sem depender do erro da constraint do banco.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select t from Tenant t where t.id = :id")
	Optional<Tenant> lockById(@Param("id") UUID id);
}
