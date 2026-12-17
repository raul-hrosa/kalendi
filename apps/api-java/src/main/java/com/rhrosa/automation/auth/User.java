package com.rhrosa.automation.auth;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Usuário (tabela global: um usuário pode ter vínculo com várias empresas). */
@Entity
@Table(name = "users")
public class User {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false, unique = true)
	private String email;

	@Column(name = "password_hash")
	private String passwordHash;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "platform_role", columnDefinition = "\"PlatformRole\"")
	private PlatformRole platformRole;

	@Column(name = "email_verified_at")
	private Instant emailVerifiedAt;

	@Column(name = "last_login_at")
	private Instant lastLoginAt;

	/** Tokens emitidos antes deste instante não valem mais (sair e redefinir a senha avançam o valor). */
	@Column(name = "sessions_valid_from")
	private Instant sessionsValidFrom;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected User() {
	}

	public User(String name, String email, String passwordHash) {
		this.name = name;
		this.email = email;
		this.passwordHash = passwordHash;
	}

	public UUID getId() { return id; }
	public Instant getEmailVerifiedAt() { return emailVerifiedAt; }

	/** Senha nova (já com hash); o nome só entra quando a conta ainda não tinha senha. */
	public void changePassword(String passwordHash) { this.passwordHash = passwordHash; }
	public void rename(String name) { this.name = name; }
	public String getName() { return name; }
	public String getEmail() { return email; }
	public String getPasswordHash() { return passwordHash; }
	public PlatformRole getPlatformRole() { return platformRole; }
	public Instant getLastLoginAt() { return lastLoginAt; }
	public Instant getSessionsValidFrom() { return sessionsValidFrom; }

	public boolean isPlatformAdmin() {
		return platformRole == PlatformRole.ADMIN;
	}

}
