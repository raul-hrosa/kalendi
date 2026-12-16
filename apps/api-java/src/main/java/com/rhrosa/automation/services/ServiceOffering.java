package com.rhrosa.automation.services;

import java.math.BigDecimal;
import java.util.UUID;

import org.hibernate.annotations.TenantId;

import com.rhrosa.automation.common.persistence.AuditedEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Serviço oferecido pela empresa (módulo Agendamento, spec 7.5). */
@Entity
@Table(name = "services")
public class ServiceOffering extends AuditedEntity {

	@Id
	@GeneratedValue
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(nullable = false, length = 24)
	private String name;

	@Column(length = 72)
	private String description;

	@Column(name = "duration_minutes", nullable = false)
	private int durationMinutes;

	@Column(precision = 10, scale = 2)
	private BigDecimal price;

	@Column(nullable = false)
	private boolean active = true;

	@Column(name = "sort_order", nullable = false)
	private int sortOrder;

	protected ServiceOffering() {
	}

	public ServiceOffering(String name, String description, int durationMinutes, BigDecimal price, boolean active,
			int sortOrder) {
		this.name = name;
		this.description = description;
		this.durationMinutes = durationMinutes;
		this.price = price;
		this.active = active;
		this.sortOrder = sortOrder;
	}

	public UUID getId() { return id; }
	public String getName() { return name; }
	public String getDescription() { return description; }
	public int getDurationMinutes() { return durationMinutes; }
	public BigDecimal getPrice() { return price; }
	public boolean isActive() { return active; }
	public int getSortOrder() { return sortOrder; }

	public void setName(String name) { this.name = name; }
	public void setDescription(String description) { this.description = description; }
	public void setDurationMinutes(int durationMinutes) { this.durationMinutes = durationMinutes; }
	public void setPrice(BigDecimal price) { this.price = price; }
	public void setActive(boolean active) { this.active = active; }
	public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
}
