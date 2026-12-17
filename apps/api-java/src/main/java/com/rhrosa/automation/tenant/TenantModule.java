package com.rhrosa.automation.tenant;

import java.io.Serializable;
import java.util.UUID;

import org.hibernate.annotations.Immutable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/** Módulo de automação ligado ou desligado para a empresa. Leitura por tenant explícito (o tenant faz parte da chave). */
@Entity
@Immutable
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

	protected TenantModule() {
	}

	public String getModuleKey() { return id.moduleKey(); }
	public boolean isEnabled() { return enabled; }
	public int getSortOrder() { return sortOrder; }
}
