package com.rhrosa.automation.platform;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.usage.TenantPlan;
import com.rhrosa.automation.usage.TenantPlanRepository;

/** Visão geral do console (spec 16.3): totais, empresas que precisam de atenção e mensagens por conversa. */
@Service
class PlatformOverviewService {

	/** Limites da tabela "Precisam de atenção". */
	static final int WAITING_HUMAN_MINUTES = 30;
	static final int NO_ACTIVITY_DAYS = 14;
	static final int ERRORS_WINDOW_HOURS = 24;
	/** Fuso dos totais "do mês" da plataforma (a operação é no Brasil). */
	private static final ZoneId PLATFORM_ZONE = ZoneId.of("America/Sao_Paulo");
	private static final NumberFormat THOUSANDS = NumberFormat.getIntegerInstance(Locale.of("pt", "BR"));

	private final TenantRepository tenants;
	private final TenantPlanRepository plans;
	private final PlatformQueries queries;

	PlatformOverviewService(TenantRepository tenants, TenantPlanRepository plans, PlatformQueries queries) {
		this.tenants = tenants;
		this.plans = plans;
		this.queries = queries;
	}

	private static String plural(int n, String one, String many) {
		return n + " " + (n == 1 ? one : many);
	}

	Map<String, Object> overview(Instant now) {
		Instant since30 = now.minus(Duration.ofDays(30));
		Instant since24h = now.minus(Duration.ofHours(ERRORS_WINDOW_HOURS));
		Instant waitingSince = now.minus(Duration.ofMinutes(WAITING_HUMAN_MINUTES));
		Instant idleSince = now.minus(Duration.ofDays(NO_ACTIVITY_DAYS));
		YearMonth month = YearMonth.from(now.atZone(PLATFORM_ZONE));
		PlatformQueries.Totals totals = queries.totals(since30, month.atDay(1).atStartOfDay(PLATFORM_ZONE).toInstant(), since24h);
		Map<String, Integer> byStatus = queries.tenantsByStatus();

		List<Tenant> live = tenants.search(false, Tenant.Status.ACTIVE, true, Tenant.Status.ARCHIVED, false, "");
		Map<UUID, TenantPlan> planOf = new LinkedHashMap<>();
		plans.findAllById(live.stream().map(Tenant::getId).toList()).forEach(p -> planOf.put(p.getTenantId(), p));
		Map<UUID, Integer> waiting = queries.waitingHumanBefore(waitingSince);
		Map<UUID, Integer> failedExec = queries.failedExecutionsSince(since24h);
		Map<UUID, Integer> failedMsg = queries.failedMessagesSince(since24h);
		Set<UUID> recent = queries.activeSince(idleSince);
		Map<UUID, Integer> delivered = queries.deliveredIn(month.toString());

		List<Map<String, Object>> attention = new ArrayList<>();
		for (Tenant t : live) {
			List<Map<String, Object>> reasons = new ArrayList<>();
			if (t.getStatus() == Tenant.Status.SUSPENDED) {
				reasons.add(reason("SUSPENDED", "Empresa suspensa"));
			}
			int w = waiting.getOrDefault(t.getId(), 0);
			if (w > 0) {
				reasons.add(reason("WAITING_HUMAN", plural(w, "conversa aguardando", "conversas aguardando")
						+ " atendente há mais de " + WAITING_HUMAN_MINUTES + " min"));
			}
			int e = failedExec.getOrDefault(t.getId(), 0);
			if (e > 0) {
				reasons.add(reason("FAILED_EXECUTIONS", plural(e, "execução", "execuções") + " com erro em 24h"));
			}
			int m = failedMsg.getOrDefault(t.getId(), 0);
			if (m > 0) {
				reasons.add(reason("FAILED_MESSAGES", plural(m, "mensagem", "mensagens") + " com falha de envio em 24h"));
			}
			TenantPlan plan = planOf.get(t.getId());
			int used = delivered.getOrDefault(t.getId(), 0);
			if (plan != null && used > plan.getIncludedMessages()) {
				reasons.add(reason("OVER_QUOTA", "Consumo acima da franquia: " + THOUSANDS.format(used) + " de "
						+ THOUSANDS.format(plan.getIncludedMessages()) + " mensagens"));
			}
			if (t.getStatus() == Tenant.Status.ACTIVE && t.getCreatedAt().isBefore(idleSince) && !recent.contains(t.getId())) {
				reasons.add(reason("NO_ACTIVITY", "Sem conversas há mais de " + NO_ACTIVITY_DAYS + " dias"));
			}
			if (!reasons.isEmpty()) {
				Map<String, Object> item = new LinkedHashMap<>();
				item.put("tenant", ref(t));
				item.put("reasons", reasons);
				attention.add(item);
			}
		}

		Map<UUID, PlatformQueries.Chattiness> chat = queries.chattinessSince(since30);
		List<Map<String, Object>> perConversation = live.stream().map(t -> {
			PlatformQueries.Chattiness c = chat.getOrDefault(t.getId(), new PlatformQueries.Chattiness(0, 0));
			Map<String, Object> row = new LinkedHashMap<>();
			row.put("tenant", ref(t));
			row.put("conversations", c.conversations());
			row.put("botMessages", c.botMessages());
			row.put("perConversation",
					c.conversations() > 0 ? Math.round((double) c.botMessages() / c.conversations() * 10) / 10.0 : null);
			return row;
		}).sorted(Comparator.comparingDouble((Map<String, Object> r) -> r.get("perConversation") == null ? -1
				: (Double) r.get("perConversation")).reversed()).toList();

		Map<String, Object> statuses = new LinkedHashMap<>();
		statuses.put("active", byStatus.getOrDefault("ACTIVE", 0));
		statuses.put("suspended", byStatus.getOrDefault("SUSPENDED", 0));
		statuses.put("archived", byStatus.getOrDefault("ARCHIVED", 0));
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("generatedAt", Iso.format(now));
		out.put("tenants", statuses);
		out.put("conversations30d", totals.conversations30d());
		out.put("messages30d", totals.messages30d());
		out.put("appointments30d", totals.appointments30d());
		out.put("conversationsThisMonth", totals.conversationsThisMonth());
		out.put("messagesThisMonth", totals.messagesThisMonth());
		out.put("failedExecutions24h", totals.failedExecutions24h());
		out.put("failedMessages24h", totals.failedMessages24h());
		out.put("waitingHuman", totals.waitingHuman());
		out.put("attention", attention);
		out.put("messagesPerConversation", perConversation);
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
