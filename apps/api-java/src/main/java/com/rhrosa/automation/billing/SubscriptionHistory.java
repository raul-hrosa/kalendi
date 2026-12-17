package com.rhrosa.automation.billing;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.common.time.Iso;

/** Histórico da assinatura: o que mudou e quando, para explicar por que uma conta está como está. */
@Component
public class SubscriptionHistory {

	private final SubscriptionEventRepository events;

	SubscriptionHistory(SubscriptionEventRepository events) {
		this.events = events;
	}

	/** Grava junto da transação de quem chama, para o fato e a mudança serem confirmados ou desfeitos juntos. */
	public void record(UUID tenantId, String type, Map<String, Object> data) {
		events.save(new SubscriptionEvent(tenantId, type, data));
	}

	@Transactional(readOnly = true)
	public List<Map<String, Object>> latest(UUID tenantId) {
		return events.findTop100ByTenantIdOrderByCreatedAtDesc(tenantId).stream().map(e -> {
			Map<String, Object> out = new LinkedHashMap<>();
			out.put("type", e.getType());
			out.put("data", e.getData());
			out.put("createdAt", Iso.format(e.getCreatedAt()));
			return out;
		}).toList();
	}
}
