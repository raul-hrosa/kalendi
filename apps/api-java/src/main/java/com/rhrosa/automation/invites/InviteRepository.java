package com.rhrosa.automation.invites;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface InviteRepository extends JpaRepository<Invite, UUID> {

	Optional<Invite> findByTokenHash(String tokenHash);

	/** Só o último link vale: os pendentes do mesmo e-mail, empresa e propósito vencem agora. */
	@Modifying
	@Query("update Invite i set i.expiresAt = :now where i.tenantId = :tenantId and i.email = :email "
			+ "and i.purpose = :purpose and i.usedAt is null and i.expiresAt > :now")
	int expirePending(@Param("tenantId") UUID tenantId, @Param("email") String email,
			@Param("purpose") InvitePurpose purpose, @Param("now") Instant now);

	/** Os convites da empresa, mais novos primeiro, com quem os gerou. */
	@Query("select new com.rhrosa.automation.invites.InviteRow(i.id, i.email, i.role, i.purpose, i.expiresAt, "
			+ "i.usedAt, i.createdAt, u.id, u.name) from Invite i left join User u on u.id = i.createdBy "
			+ "where i.tenantId = :tenantId order by i.createdAt desc")
	List<InviteRow> findRows(@Param("tenantId") UUID tenantId, Pageable page);

	@Query("select count(i) from Invite i where i.tenantId = :tenantId and i.usedAt is null and i.expiresAt > :now")
	long countPending(@Param("tenantId") UUID tenantId, @Param("now") Instant now);

	/** Vence agora o link que ainda vale: de duas revogações simultâneas, só uma devolve 1. */
	@Modifying
	@Query("update Invite i set i.expiresAt = :now where i.id = :id and i.usedAt is null and i.expiresAt > :now")
	int expire(@Param("id") UUID id, @Param("now") Instant now);

	/** Marca como usado só se ainda valer: de dois aceites simultâneos, só um devolve 1. */
	@Modifying
	@Query("update Invite i set i.usedAt = :now where i.id = :id and i.usedAt is null and i.expiresAt > :now")
	int claim(@Param("id") UUID id, @Param("now") Instant now);
}
