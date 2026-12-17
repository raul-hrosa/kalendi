package com.rhrosa.automation.platform;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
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
import com.rhrosa.automation.demo.DemoData;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.common.web.Like;
import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.conversations.ChannelAccount;
import com.rhrosa.automation.conversations.ChannelAccountRepository;
import com.rhrosa.automation.conversations.ChannelType;
import com.rhrosa.automation.dashboard.DashboardPeriod;
import com.rhrosa.automation.dashboard.DashboardService;
import com.rhrosa.automation.engine.BotMessages;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.faq.FaqRepository;
import com.rhrosa.automation.invites.InvitesService;
import com.rhrosa.automation.services.ServiceRepository;
import com.rhrosa.automation.tenant.BusinessHoursJson;
import com.rhrosa.automation.tenant.BusinessTemplates;
import com.rhrosa.automation.tenant.Tenant;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettings;
import com.rhrosa.automation.tenant.TenantSettingsRepository;
import com.rhrosa.automation.usage.TenantPlan;
import com.rhrosa.automation.usage.TenantPlanRepository;

import tools.jackson.databind.JsonNode;

/** Empresas no console (spec 7.9 e 16.3): modelos de ramo, lista, detalhe e edição. */
@Service
class PlatformTenantsService {

	private static final Duration WINDOW = Duration.ofDays(30);
	private static final Map<Tenant.Status, String> STATUS_ACTION = Map.of(Tenant.Status.ACTIVE, "tenant.reactivated",
			Tenant.Status.SUSPENDED, "tenant.suspended", Tenant.Status.ARCHIVED, "tenant.archived");

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;
	private final TenantPlanRepository plans;
	private final ChannelAccountRepository channels;
	private final MembershipRepository memberships;
	private final ServiceRepository services;
	private final FaqRepository faq;
	private final ContactRepository contacts;
	private final InvitesService invites;
	private final DashboardService dashboard;
	private final PlatformQueries queries;
	private final AuditService audit;
	private final TransactionTemplate transactions;
	private final DemoData demo;

	PlatformTenantsService(TenantRepository tenants, TenantSettingsRepository settings, TenantPlanRepository plans,
			ChannelAccountRepository channels, MembershipRepository memberships, ServiceRepository services,
			FaqRepository faq, ContactRepository contacts, InvitesService invites, DashboardService dashboard,
			PlatformQueries queries, AuditService audit, TransactionTemplate transactions, DemoData demo) {
		this.tenants = tenants;
		this.settings = settings;
		this.plans = plans;
		this.channels = channels;
		this.memberships = memberships;
		this.services = services;
		this.faq = faq;
		this.contacts = contacts;
		this.invites = invites;
		this.dashboard = dashboard;
		this.queries = queries;
		this.audit = audit;
		this.transactions = transactions;
		this.demo = demo;
	}

	/** Apaga contatos, conversas, mensagens e agendamentos e recria o histórico de demonstração. */
	Map<String, Object> demoReset(UUID id, Actor actor) {
		detailExists(id);
		Map<String, Integer> counts = demo.reset(id).counts();
		audit.record(AuditEntry.of("demo.reset", actor.userId(), id, actor.ip()).withMetadata(new java.util.LinkedHashMap<String, Object>(counts)));
		return Map.of("ok", true, "counts", counts);
	}

	/** 404 "Empresa não encontrado" se a empresa não existe. */
	void detailExists(UUID id) {
		if (!tenants.existsById(id)) {
			throw IdPath.notFound("Empresa");
		}
	}

	static String simulatorPath(String slug) {
		return "/simulator/" + slug;
	}

	// ───────────── modelos ─────────────

	Map<String, Object> templates() {
		List<Map<String, Object>> items = new ArrayList<>();
		for (Tenant.BusinessType type : List.of(Tenant.BusinessType.CLINIC, Tenant.BusinessType.SALON,
				Tenant.BusinessType.PSYCHOLOGIST, Tenant.BusinessType.OTHER)) {
			BusinessTemplates.Template t = BusinessTemplates.of(type);
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("businessType", t.businessType());
			item.put("label", t.label());
			item.put("vocabulary", t.vocabulary());
			item.put("businessHours", BusinessHoursJson.toStored(t.businessHours()));
			item.put("modules", t.modules().stream().map(ModuleKey::key).toList());
			item.put("services", t.services().stream().map(s -> {
				Map<String, Object> service = new LinkedHashMap<>();
				service.put("name", s.name());
				service.put("description", s.description());
				service.put("durationMinutes", s.durationMinutes());
				return service;
			}).toList());
			item.put("faq", t.faq());
			item.put("messages", BotMessages.defaultsAsMap());
			items.add(item);
		}
		return Map.of("items", items);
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
		Map<UUID, List<String>> active = queries.activeChannels(ids);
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
			item.put("conversations30d", s.conversations());
			item.put("appointments30d", s.appointments());
			item.put("waitingHuman", s.waitingHuman());
			item.put("lastActivityAt", s.lastActivityAt() == null ? null : Iso.format(s.lastActivityAt()));
			item.put("activeChannels", active.getOrDefault(t.getId(), List.of()));
			return item;
		}).toList();
		return Map.of("items", items);
	}

	// ───────────── detalhe ─────────────

	Map<String, Object> detail(UUID id) {
		Tenant tenant = tenants.findById(id).orElseThrow(() -> IdPath.notFound("Empresa"));
		TenantSettings config = settings.findById(id).orElse(null);
		Map<String, Object> counts = new LinkedHashMap<>();
		counts.put("members", memberships.countByTenant(id));
		counts.put("pendingInvites", invites.pendingCount(id));
		Object metrics = TenantContext.runAs(id, () -> {
			counts.put("services", services.count());
			counts.put("faqEntries", faq.count());
			counts.put("contacts", contacts.count());
			return dashboard.overview(DashboardPeriod.DAYS_30);
		});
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
		out.put("channels", channels.findByTenantIdOrderByCreatedAtAsc(id).stream()
				.map(PlatformTenantsService::channel).toList());
		out.put("simulator", simulator(tenant, config));
		out.put("counts", counts);
		out.put("metrics", metrics);
		return out;
	}

	static Map<String, Object> simulator(Tenant tenant, TenantSettings config) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("enabled", config != null && config.isSimulatorEnabled());
		out.put("accessCodeRequired", config != null && config.getSimulatorAccessCodeHash() != null);
		out.put("path", simulatorPath(tenant.getSlug()));
		return out;
	}

	static Map<String, Object> plan(TenantPlan p) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("plan", p.getPlan());
		out.put("monthlyPriceCents", p.getMonthlyPriceCents());
		out.put("setupFeeCents", p.getSetupFeeCents());
		out.put("includedMessages", p.getIncludedMessages());
		out.put("overagePriceCents", p.getOveragePriceCents());
		out.put("billingCycle", p.getBillingCycle());
		out.put("startedAt", p.getStartedAt().toString());
		return out;
	}

	static Map<String, Object> channel(ChannelAccount c) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("id", c.getId());
		out.put("channelType", c.getChannelType());
		out.put("externalId", c.getExternalId());
		out.put("active", c.isActive());
		Object phone = c.getChannelType() == ChannelType.WHATSAPP_CLOUD && c.getConfig() != null
				? c.getConfig().get("displayPhone") : null;
		out.put("displayPhone", phone instanceof String s ? s : null);
		out.put("createdAt", Iso.format(c.getCreatedAt()));
		return out;
	}

	// ───────────── edição ─────────────

	static AppException slugTaken() {
		return new AppException(ErrorCode.CONFLICT, "Este endereço já está em uso por outra empresa", HttpStatus.CONFLICT,
				List.of(Map.of("path", "slug", "message", "Este endereço já está em uso")));
	}

	/** O endereço serve de slug da empresa e de endereço do simulador: nenhum dos dois pode estar com outra empresa. */
	void assertSlugFree(String slug, UUID except) {
		boolean taken = tenants.findBySlug(slug).filter(t -> !t.getId().equals(except)).isPresent()
				|| channels.ownerOf(ChannelType.SIMULATOR, slug).filter(owner -> !owner.equals(except)).isPresent();
		if (taken) {
			throw slugTaken();
		}
	}

	Map<String, Object> update(UUID id, JsonNode body, Actor actor) {
		Tenant current = tenants.findById(id).orElseThrow(() -> IdPath.notFound("Empresa"));
		PlatformInputs.TenantChanges in = PlatformInputs.tenantChanges(body);
		String oldSlug = current.getSlug();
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
					// O canal do simulador usa o slug como external_id (spec 3.4).
					channels.moveAddress(id, ChannelType.SIMULATOR, oldSlug, in.slug());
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
