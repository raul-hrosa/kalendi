package com.rhrosa.automation.platform;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;

/** Visão geral do console: empresas por status, agendamentos e as empresas que precisam de atenção. */
@Service
class PlatformOverviewService {

	/** Sem nenhum agendamento criado nesse prazo, a empresa entra na tabela "Precisam de atenção". */
	static final int NO_ACTIVITY_DAYS = 14;

	private final TenantRepository tenants;
	private final PlatformQueries queries;

	PlatformOverviewService(TenantRepository tenants, PlatformQueries queries) {
		this.tenants = tenants;
		this.queries = queries;
	}

	Map<String, Object> overview(Instant now) {
		Instant idleSince = now.minus(Duration.ofDays(NO_ACTIVITY_DAYS));
		Map<String, Integer> byStatus = queries.tenantsByStatus();
		List<Tenant> live = tenants.search(false, Tenant.Status.ACTIVE, true, Tenant.Status.ARCHIVED, false, "");
		Set<UUID> recent = queries.activeSince(idleSince);

		List<Map<String, Object>> attention = new ArrayList<>();
		for (Tenant t : live) {
			List<Map<String, Object>> reasons = new ArrayList<>();
			if (t.getStatus() == Tenant.Status.SUSPENDED) {
				reasons.add(reason("SUSPENDED", "Empresa suspensa"));
			}
			if (t.getStatus() == Tenant.Status.ACTIVE && t.getCreatedAt().isBefore(idleSince) && !recent.contains(t.getId())) {
				reasons.add(reason("NO_ACTIVITY", "Sem agendamentos há mais de " + NO_ACTIVITY_DAYS + " dias"));
			}
			if (!reasons.isEmpty()) {
				Map<String, Object> item = new LinkedHashMap<>();
				item.put("tenant", ref(t));
				item.put("reasons", reasons);
				attention.add(item);
			}
		}

		Map<String, Object> statuses = new LinkedHashMap<>();
		statuses.put("active", byStatus.getOrDefault("ACTIVE", 0));
		statuses.put("suspended", byStatus.getOrDefault("SUSPENDED", 0));
		statuses.put("archived", byStatus.getOrDefault("ARCHIVED", 0));
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("generatedAt", Iso.format(now));
		out.put("tenants", statuses);
		out.put("appointments30d", queries.appointmentsSince(now.minus(Duration.ofDays(30))));
		out.put("attention", attention);
		return out;
	}

	private static Map<String, Object> reason(String kind, String message) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("kind", kind);
		out.put("message", message);
		return out;
	}

	private static Map<String, Object> ref(Tenant t) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", t.getId());
		out.put("name", t.getName());
		out.put("slug", t.getSlug());
		out.put("status", t.getStatus());
		return out;
	}
}
