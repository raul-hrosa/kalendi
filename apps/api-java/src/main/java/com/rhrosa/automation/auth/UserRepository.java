package com.rhrosa.automation.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface UserRepository extends JpaRepository<User, UUID> {

	Optional<User> findByEmail(String email);

	@Transactional
	@Modifying
	@Query("update User u set u.lastLoginAt = :at where u.id = :id")
	void touchLogin(@Param("id") UUID id, @Param("at") Instant at);

	@Transactional
	@Modifying
	@Query("update User u set u.emailVerifiedAt = :at where u.id = :id")
	void markEmailVerified(@Param("id") UUID id, @Param("at") Instant at);

	/** Invalida todos os tokens emitidos antes de {@code at} (sair, redefinir a senha). */
	@Transactional
	@Modifying
	@Query("update User u set u.sessionsValidFrom = :at where u.id = :id")
	void revokeSessions(@Param("id") UUID id, @Param("at") Instant at);
}
