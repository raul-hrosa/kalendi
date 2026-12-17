package com.rhrosa.automation.publicapi;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface PatientAccessLinkRepository extends JpaRepository<PatientAccessLink, UUID> {

	Optional<PatientAccessLink> findByTokenHash(String tokenHash);

	/** Marca como usado só se ainda valer: de duas trocas simultâneas, só uma devolve 1. */
	@Modifying
	@Query("update PatientAccessLink l set l.usedAt = :now where l.id = :id and l.usedAt is null and l.expiresAt > :now")
	int claim(@Param("id") UUID id, @Param("now") Instant now);
}
