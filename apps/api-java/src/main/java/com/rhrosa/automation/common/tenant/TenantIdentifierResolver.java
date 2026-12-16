package com.rhrosa.automation.common.tenant;

import java.util.UUID;

import org.hibernate.context.spi.CurrentTenantIdentifierResolver;
import org.springframework.stereotype.Component;

/**
 * Entrega ao Hibernate o tenant da execução. Sem tenant, devolve um UUID zerado que nenhuma empresa tem:
 * leituras não encontram nada e escritas esbarram na FK tenant_id -> tenants.id.
 */
@Component
public class TenantIdentifierResolver implements CurrentTenantIdentifierResolver<UUID> {

	public static final UUID NO_TENANT = new UUID(0L, 0L);

	@Override
	public UUID resolveCurrentTenantIdentifier() {
		return TenantContext.current().orElse(NO_TENANT);
	}

	@Override
	public boolean validateExistingCurrentSessions() {
		return true;
	}
}
