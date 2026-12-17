package com.rhrosa.automation.auth;

import java.time.Instant;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.tenant.Tenant;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

/** Vínculo de um usuário com uma empresa (tabela global: não filtra por tenant). */
@Entity
@Table(name = "tenant_memberships")
public class Membership {

	@EmbeddedId
	private MembershipId id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@MapsId("tenantId")
	@JoinColumn(name = "tenant_id")
	private Tenant tenant;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"MembershipRole\"")
	private MembershipRole role = MembershipRole.ADMIN;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	protected Membership() {
	}

	public Membership(User user, Tenant tenant, MembershipRole role) {
		this.id = new MembershipId(user.getId(), tenant.getId());
		this.tenant = tenant;
		this.role = role;
	}

	public MembershipId getId() { return id; }
	public Tenant getTenant() { return tenant; }
	public MembershipRole getRole() { return role; }
	public Instant getCreatedAt() { return createdAt; }
	public void changeRole(MembershipRole role) { this.role = role; }
}
