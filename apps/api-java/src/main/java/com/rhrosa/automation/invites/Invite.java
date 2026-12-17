package com.rhrosa.automation.invites;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.auth.MembershipRole;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Convite ou redefinição de senha (spec 3.3). Sem {@code @TenantId}: o aceite é público e começa pelo token, antes de
 * existir empresa no contexto. Só o hash do token fica no banco.
 */
@Entity
@Table(name = "invites")
public class Invite {

	@Id
	@GeneratedValue
	private UUID id;

	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(nullable = false, updatable = false)
	private String email;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, updatable = false, columnDefinition = "\"MembershipRole\"")
	private MembershipRole role;

	@Column(name = "token_hash", nullable = false, updatable = false)
	private String tokenHash;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, updatable = false, columnDefinition = "\"InvitePurpose\"")
	private InvitePurpose purpose;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "created_by", nullable = false, updatable = false)
	private UUID createdBy;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected Invite() {
	}

	public Invite(UUID tenantId, String email, MembershipRole role, InvitePurpose purpose, String tokenHash,
			Instant expiresAt, UUID createdBy) {
		this.tenantId = tenantId;
		this.email = email;
		this.role = role;
		this.purpose = purpose;
		this.tokenHash = tokenHash;
		this.expiresAt = expiresAt;
		this.createdBy = createdBy;
	}

	public UUID getId() { return id; }
	public UUID getTenantId() { return tenantId; }
	public String getEmail() { return email; }
	public MembershipRole getRole() { return role; }
	public InvitePurpose getPurpose() { return purpose; }
	public Instant getExpiresAt() { return expiresAt; }
	public Instant getUsedAt() { return usedAt; }
}
