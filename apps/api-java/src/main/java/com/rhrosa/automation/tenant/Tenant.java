package com.rhrosa.automation.tenant;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Empresa (tabela global: não pertence a nenhum tenant). */
@Entity
@Table(name = "tenants")
public class Tenant {

	public enum Status { ACTIVE, SUSPENDED, ARCHIVED }

	public enum BusinessType { CLINIC, SALON, PSYCHOLOGIST, OTHER }

	@Id
	@GeneratedValue
	private UUID id;

	@Column(nullable = false)
	private String name;

	@Column(nullable = false, unique = true)
	private String slug;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(name = "business_type", nullable = false, columnDefinition = "\"BusinessType\"")
	private BusinessType businessType = BusinessType.OTHER;

	@Column(nullable = false)
	private String timezone = "America/Sao_Paulo";

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"TenantStatus\"")
	private Status status = Status.ACTIVE;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected Tenant() {
	}

	public Tenant(String name, String slug) {
		this.name = name;
		this.slug = slug;
	}

	public UUID getId() { return id; }
	public String getName() { return name; }
	public String getSlug() { return slug; }
	public BusinessType getBusinessType() { return businessType; }
	public String getTimezone() { return timezone; }
	public Status getStatus() { return status; }
	public Instant getCreatedAt() { return createdAt; }
	public Instant getUpdatedAt() { return updatedAt; }
}
