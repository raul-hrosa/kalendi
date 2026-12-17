package com.rhrosa.automation.tenant;

import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.rhrosa.automation.common.persistence.AuditedEntity;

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
public class Tenant extends AuditedEntity {

	public enum Status { ACTIVE, SUSPENDED, ARCHIVED }

	/** O produto atende só psicólogas; o tipo no banco ainda tem os outros valores, sem uso. */
	public enum BusinessType { PSYCHOLOGIST }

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
	private BusinessType businessType = BusinessType.PSYCHOLOGIST;

	@Column(nullable = false)
	private String timezone = "America/Sao_Paulo";

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.NAMED_ENUM)
	@Column(nullable = false, columnDefinition = "\"TenantStatus\"")
	private Status status = Status.ACTIVE;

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

	public void rename(String name) { this.name = name; }
	public void changeSlug(String slug) { this.slug = slug; }
	public void changeTimezone(String timezone) { this.timezone = timezone; }
	public void changeStatus(Status status) { this.status = status; }
}
