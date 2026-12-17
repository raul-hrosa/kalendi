package com.rhrosa.automation.billing;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.catalog.Addon;
import com.rhrosa.automation.catalog.AddonRepository;
import com.rhrosa.automation.catalog.Feature;
import com.rhrosa.automation.catalog.FeatureGrant;
import com.rhrosa.automation.catalog.Plan;
import com.rhrosa.automation.catalog.PlanRepository;

/**
 * A única pergunta que o resto do código faz sobre planos: esta empresa tem o recurso X? Qual a cota? Soma o que o
 * plano e os complementos ativos agora liberam. Hoje nenhum recurso é bloqueado por aqui.
 */
@Service
public class Entitlements {

	private final SubscriptionItems items;
	private final PlanRepository plans;
	private final AddonRepository addons;

	Entitlements(SubscriptionItems items, PlanRepository plans, AddonRepository addons) {
		this.items = items;
		this.plans = plans;
		this.addons = addons;
	}

	/** Recurso → cota somada; cota nula quando o recurso só liga ou desliga. */
	@Transactional(readOnly = true)
	public Map<String, Integer> granted(UUID tenantId) {
		return granted(tenantId, Instant.now());
	}

	@Transactional(readOnly = true)
	public Map<String, Integer> granted(UUID tenantId, Instant now) {
		Map<String, Integer> out = new LinkedHashMap<>();
		for (SubscriptionItem item : items.activeAt(tenantId, now)) {
			Iterable<FeatureGrant> grants = item.getKind() == ItemKind.PLAN
					? plans.findById(item.getItemKey()).map(Plan::getFeatures).orElse(java.util.List.of())
					: addons.findById(item.getItemKey()).map(Addon::getFeatures).orElse(java.util.List.of());
			for (FeatureGrant g : grants) {
				out.merge(g.getFeatureKey(), g.getQuota() == null ? -1 : g.getQuota(),
						(a, b) -> a < 0 || b < 0 ? Math.max(a, b) : a + b);
			}
		}
		out.replaceAll((k, v) -> v < 0 ? null : v);
		return out;
	}

	public boolean has(UUID tenantId, Feature feature) {
		return granted(tenantId).containsKey(feature.name());
	}

	/** Cota do recurso; 0 quando a empresa não o tem (ou quando ele só liga e desliga). */
	public int quota(UUID tenantId, Feature feature) {
		Integer q = granted(tenantId).get(feature.name());
		return q == null ? 0 : q;
	}
}
