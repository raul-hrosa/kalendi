package com.rhrosa.automation.auth;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, MembershipId> {

	/** Vínculos do usuário com a empresa já carregada (uma consulta só), em ordem de nome. */
	@Query("select m from Membership m join fetch m.tenant t where m.id.userId = :userId order by t.name")
	List<Membership> findAllByUser(@Param("userId") UUID userId);

	@Query("select m from Membership m join fetch m.tenant where m.id.userId = :userId and m.id.tenantId = :tenantId")
	Optional<Membership> findByUserAndTenant(@Param("userId") UUID userId, @Param("tenantId") UUID tenantId);
}
