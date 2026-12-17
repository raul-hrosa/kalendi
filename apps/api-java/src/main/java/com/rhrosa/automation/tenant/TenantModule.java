package com.rhrosa.automation.tenant;

import java.io.Serializable;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * Módulo de automação ligado ou desligado para a empresa. O tenant faz parte da chave, então a leitura é por
 * tenant explícito; só o console da plataforma o altera.
 */
@Entity
@Table(name = "tenant_modules")
public class TenantModule {

	@Embeddable
	public record Key(@Column(name = "tenant_id") UUID tenantId, @Column(name = "module_key") String moduleKey)
			implements Serializable {
	}

	@EmbeddedId
	private Key id;

	@Column(nullable = false)
	private boolean enabled;

	@Column(name = "sort_order", nullable = false)
	private int sortOrder;

	@JdbcTypeCode(SqlTypes.JSON)
	@Column(nullable = false, columnDefinition = "jsonb")
	private Map<String, Object> config = Map.of();

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected TenantModule() {
	}

	public TenantModule(UUID tenantId, String moduleKey, boolean enabled, int sortOrder, Map<String, Object> config) {
		this.id = new Key(tenantId, moduleKey);
		this.enabled = enabled;
		this.sortOrder = sortOrder;
		this.config = config;
	}

	public String getModuleKey() { return id.moduleKey(); }
	public boolean isEnabled() { return enabled; }
	public int getSortOrder() { return sortOrder; }
	public Map<String, Object> getConfig() { return config; }
	public Instant getUpdatedAt() { return updatedAt; }

	public void setEnabled(boolean enabled) { this.enabled = enabled; }
	public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
	public void setConfig(Map<String, Object> config) { this.config = config; }
}
