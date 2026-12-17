package com.rhrosa.automation.automation;

import java.util.UUID;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.TenantId;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Fluxo de automação cadastrado para a empresa (hoje só o {@code core_v1}). */
@Entity
@Immutable
@Table(name = "automation_flows")
public class AutomationFlow {

	@Id
	private UUID id;

	@TenantId
	@Column(name = "tenant_id", nullable = false, updatable = false)
	private UUID tenantId;

	@Column(nullable = false)
	private String key;

	@Column(nullable = false)
	private boolean active;

	protected AutomationFlow() {
	}

	public UUID getId() { return id; }
	public String getKey() { return key; }
	public boolean isActive() { return active; }
}
