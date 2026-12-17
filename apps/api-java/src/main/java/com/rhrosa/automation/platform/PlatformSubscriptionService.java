package com.rhrosa.automation.platform;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.billing.SubscriptionHistory;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.tenant.TenantRepository;

/** Consulta da assinatura de uma empresa pelo console. */
@Service
class PlatformSubscriptionService {

	private final SubscriptionHistory history;
	private final TenantRepository tenants;

	PlatformSubscriptionService(SubscriptionHistory history, TenantRepository tenants) {
		this.history = history;
		this.tenants = tenants;
	}

	@Transactional(readOnly = true)
	List<Map<String, Object>> history(UUID tenantId) {
		tenants.findById(tenantId).orElseThrow(() -> IdPath.notFound("Empresa"));
		return history.latest(tenantId);
	}
}
