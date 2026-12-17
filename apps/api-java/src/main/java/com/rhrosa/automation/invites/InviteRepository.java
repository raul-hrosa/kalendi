package com.rhrosa.automation.invites;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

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

	/** Marca como usado só se ainda valer: de dois aceites simultâneos, só um devolve 1. */
	@Modifying
	@Query("update Invite i set i.usedAt = :now where i.id = :id and i.usedAt is null and i.expiresAt > :now")
	int claim(@Param("id") UUID id, @Param("now") Instant now);
}
