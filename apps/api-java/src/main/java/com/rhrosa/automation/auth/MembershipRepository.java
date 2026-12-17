package com.rhrosa.automation.auth;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, MembershipId> {

	/** E-mails dos usuários com o papel na empresa, do vínculo mais antigo para o mais novo. */
	@org.springframework.data.jpa.repository.Query("select u.email from Membership m, User u where m.id.tenantId = :tenantId "
			+ "and u.id = m.id.userId and m.role = :role order by m.createdAt asc")
	java.util.List<String> findEmailsByRole(@org.springframework.data.repository.query.Param("tenantId") java.util.UUID tenantId,
			@org.springframework.data.repository.query.Param("role") MembershipRole role,
			org.springframework.data.domain.Pageable page);

	/** Vínculos do usuário com a empresa já carregada (uma consulta só), em ordem de nome. */
	@Query("select m from Membership m join fetch m.tenant t where m.id.userId = :userId order by t.name")
	List<Membership> findAllByUser(@Param("userId") UUID userId);

	@Query("select m from Membership m join fetch m.tenant where m.id.userId = :userId and m.id.tenantId = :tenantId")
	Optional<Membership> findByUserAndTenant(@Param("userId") UUID userId, @Param("tenantId") UUID tenantId);
}
