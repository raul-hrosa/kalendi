package com.rhrosa.automation.platform;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.billing.Subscription;
import com.rhrosa.automation.billing.SubscriptionRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.common.web.Like;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.invites.InvitesService;
import com.rhrosa.automation.services.ServiceRepository;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.usage.TenantPlan;
import com.rhrosa.automation.usage.TenantPlanRepository;

import tools.jackson.databind.JsonNode;

/** Empresas no console: lista, detalhe e edição. */
@Service
class PlatformTenantsService {

	private static final Duration WINDOW = Duration.ofDays(30);
	private static final Map<Tenant.Status, String> STATUS_ACTION = Map.of(Tenant.Status.ACTIVE, "tenant.reactivated",
			Tenant.Status.SUSPENDED, "tenant.suspended", Tenant.Status.ARCHIVED, "tenant.archived");

	private final TenantRepository tenants;
	private final TenantPlanRepository plans;
	private final MembershipRepository memberships;
	private final ServiceRepository services;
	private final ContactRepository contacts;
	private final InvitesService invites;
	private final PlatformQueries queries;
	private final AuditService audit;
	private final TransactionTemplate transactions;
	private final SubscriptionRepository subscriptions;

	PlatformTenantsService(TenantRepository tenants, TenantPlanRepository plans, MembershipRepository memberships,
			ServiceRepository services, ContactRepository contacts, InvitesService invites, PlatformQueries queries,
			AuditService audit, TransactionTemplate transactions, SubscriptionRepository subscriptions) {
		this.subscriptions = subscriptions;
		this.tenants = tenants;
		this.plans = plans;
		this.memberships = memberships;
		this.services = services;
		this.contacts = contacts;
		this.invites = invites;
		this.queries = queries;
		this.audit = audit;
		this.transactions = transactions;
	}

	/** 404 "Empresa não encontrado" se a empresa não existe. */
	void detailExists(UUID id) {
		if (!tenants.existsById(id)) {
			throw IdPath.notFound("Empresa");
		}
	}

	// ───────────── lista ─────────────

	Map<String, Object> list(String search, String status) {
		String text = search == null ? "" : search.trim();
		boolean all = "ALL".equals(status);
		Tenant.Status only = status == null || all ? null : Tenant.Status.valueOf(status);
		List<Tenant> found = tenants.search(only != null, only == null ? Tenant.Status.ACTIVE : only,
				status == null, Tenant.Status.ARCHIVED, !text.isEmpty(), Like.contains(text.toLowerCase(Locale.ROOT)));
		List<UUID> ids = found.stream().map(Tenant::getId).toList();
		Map<UUID, PlatformQueries.Stats> stats = queries.stats(ids, Instant.now().minus(WINDOW));
		Map<UUID, TenantPlan> planOf = new LinkedHashMap<>();
		plans.findAllById(ids).forEach(p -> planOf.put(p.getTenantId(), p));
		List<Map<String, Object>> items = found.stream().map(t -> {
			PlatformQueries.Stats s = stats.getOrDefault(t.getId(), PlatformQueries.Stats.NONE);
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("id", t.getId());
			item.put("name", t.getName());
			item.put("slug", t.getSlug());
			item.put("businessType", t.getBusinessType());
			item.put("status", t.getStatus());
			item.put("plan", planOf.containsKey(t.getId()) ? planOf.get(t.getId()).getPlan() : null);
			item.put("createdAt", Iso.format(t.getCreatedAt()));
			item.put("appointments30d", s.appointments());
			item.put("lastActivityAt", s.lastActivityAt() == null ? null : Iso.format(s.lastActivityAt()));
			return item;
		}).toList();
		return Map.of("items", items);
	}

	// ───────────── detalhe ─────────────

	Map<String, Object> detail(UUID id) {
		Tenant tenant = tenants.findById(id).orElseThrow(() -> IdPath.notFound("Empresa"));
		Map<String, Object> counts = new LinkedHashMap<>();
		counts.put("members", memberships.countByTenant(id));
		counts.put("pendingInvites", invites.pendingCount(id));
		TenantContext.runAs(id, () -> {
			counts.put("services", services.count());
			counts.put("contacts", contacts.count());
			return null;
		});
		counts.put("appointments30d", queries.stats(List.of(id), Instant.now().minus(WINDOW))
				.getOrDefault(id, PlatformQueries.Stats.NONE).appointments());
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", tenant.getId());
		out.put("name", tenant.getName());
		out.put("slug", tenant.getSlug());
		out.put("businessType", tenant.getBusinessType());
		out.put("timezone", tenant.getTimezone());
		out.put("status", tenant.getStatus());
		out.put("createdAt", Iso.format(tenant.getCreatedAt()));
		out.put("updatedAt", Iso.format(tenant.getUpdatedAt()));
		out.put("plan", plans.findById(id).map(PlatformTenantsService::plan).orElse(null));
		Instant now = Instant.now();
		out.put("subscription", subscriptions.findById(id).map(s -> subscription(s, now)).orElse(null));
		out.put("publicBookingPath", "/agenda/" + tenant.getSlug());
		out.put("counts", counts);
		return out;
	}

	/** Situação da assinatura para o console: estado, teste, cortesia e se o painel está só para leitura. */
	static Map<String, Object> subscription(Subscription s, Instant now) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("status", s.getStatus());
		out.put("trialEndsAt", Iso.format(s.getTrialEndsAt()));
		out.put("courtesyUntil", s.getCourtesyUntil() == null ? null : Iso.format(s.getCourtesyUntil()));
		out.put("currentPeriodEnd", s.getCurrentPeriodEnd() == null ? null : Iso.format(s.getCurrentPeriodEnd()));
		out.put("readOnly", s.readOnly(now));
		return out;
	}

	static Map<String, Object> plan(TenantPlan p) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("plan", p.getPlan());
		out.put("monthlyPriceCents", p.getMonthlyPriceCents());
		out.put("setupFeeCents", p.getSetupFeeCents());
		out.put("billingCycle", p.getBillingCycle());
		out.put("startedAt", p.getStartedAt().toString());
		return out;
	}

	// ───────────── edição ─────────────

	static AppException slugTaken() {
		return new AppException(ErrorCode.CONFLICT, "Este endereço já está em uso por outra empresa", HttpStatus.CONFLICT,
				List.of(Map.of("path", "slug", "message", "Este endereço já está em uso")));
	}

	/** O endereço da empresa (slug) não pode estar com outra empresa. */
	void assertSlugFree(String slug, UUID except) {
		boolean taken = tenants.findBySlug(slug).filter(t -> !t.getId().equals(except)).isPresent();
		if (taken) {
			throw slugTaken();
		}
	}

	Map<String, Object> update(UUID id, JsonNode body, Actor actor) {
		Tenant current = tenants.findById(id).orElseThrow(() -> IdPath.notFound("Empresa"));
		PlatformInputs.TenantChanges in = PlatformInputs.tenantChanges(body);
		Map<String, Map<String, Object>> changes = new LinkedHashMap<>();
		change(changes, "name", current.getName(), in.name());
		change(changes, "slug", current.getSlug(), in.slug());
		change(changes, "timezone", current.getTimezone(), in.timezone());
		change(changes, "status", current.getStatus() == null ? null : current.getStatus().name(),
				in.status() == null ? null : in.status().name());
		if (changes.isEmpty()) {
			return detail(id);
		}
		if (changes.containsKey("slug")) {
			assertSlugFree(in.slug(), id);
		}
		try {
			transactions.executeWithoutResult(t -> {
				Tenant tenant = tenants.findById(id).orElseThrow();
				if (in.name() != null) {
					tenant.rename(in.name());
				}
				if (in.timezone() != null) {
					tenant.changeTimezone(in.timezone());
				}
				if (in.status() != null) {
					tenant.changeStatus(in.status());
				}
				if (changes.containsKey("slug")) {
					tenant.changeSlug(in.slug());
				}
				tenants.flush();
			});
		}
		catch (DataIntegrityViolationException e) {
			throw slugTaken();
		}
		Map<String, Map<String, Object>> rest = new LinkedHashMap<>(changes);
		Map<String, Object> status = rest.remove("status");
		if (!rest.isEmpty()) {
			audit.record(AuditEntry.of("tenant.updated", actor.userId(), id, actor.ip()).withMetadata(Map.of("changes", rest)));
		}
		if (status != null) {
			Map<String, Object> meta = new LinkedHashMap<>();
			meta.put("from", status.get("from"));
			meta.put("to", status.get("to"));
			if (in.reason() != null) {
				meta.put("reason", in.reason());
			}
			audit.record(AuditEntry.of(STATUS_ACTION.get(in.status()), actor.userId(), id, actor.ip()).withMetadata(meta));
		}
		return detail(id);
	}

	private static void change(Map<String, Map<String, Object>> changes, String key, Object before, Object to) {
		if (to != null && !Objects.equals(before, to)) {
			Map<String, Object> pair = new LinkedHashMap<>();
			pair.put("from", before);
			pair.put("to", to);
			changes.put(key, pair);
		}
	}
}
