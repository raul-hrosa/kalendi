package com.rhrosa.automation.signup;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface EmailVerificationRepository extends JpaRepository<EmailVerification, UUID> {

	Optional<EmailVerification> findByTokenHash(String tokenHash);

	/** Marca como usado só se ainda valer: de duas verificações simultâneas, só uma devolve 1. */
	@Modifying
	@Query("update EmailVerification v set v.usedAt = :now where v.id = :id and v.usedAt is null and v.expiresAt > :now")
	int claim(@Param("id") UUID id, @Param("now") Instant now);
}
