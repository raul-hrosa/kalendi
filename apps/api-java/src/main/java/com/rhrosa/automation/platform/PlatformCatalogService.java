package com.rhrosa.automation.platform;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.catalog.Addon;
import com.rhrosa.automation.catalog.AddonRepository;
import com.rhrosa.automation.catalog.Feature;
import com.rhrosa.automation.catalog.FeatureGrant;
import com.rhrosa.automation.catalog.Plan;
import com.rhrosa.automation.catalog.PlanRepository;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.IdPath;

/** Cadastro de planos e complementos pelo console. Mudar preço só vale para novas contratações; tudo é auditado. */
@Service
class PlatformCatalogService {

	private final PlanRepository plans;
	private final AddonRepository addons;
	private final AuditService audit;

	PlatformCatalogService(PlanRepository plans, AddonRepository addons, AuditService audit) {
		this.plans = plans;
		this.addons = addons;
		this.audit = audit;
	}

	@Transactional(readOnly = true)
	Map<String, Object> catalog() {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("plans", plans.findAllByOrderBySortOrderAscKeyAsc().stream().map(PlatformCatalogService::view).toList());
		out.put("addons", addons.findAllByOrderBySortOrderAscKeyAsc().stream().map(PlatformCatalogService::view).toList());
		List<Map<String, Object>> features = new ArrayList<>();
		for (Feature f : Feature.values()) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("key", f.name());
			item.put("label", f.label());
			item.put("kind", f.kind().name());
			features.add(item);
		}
		out.put("features", features);
		return out;
	}

	@Transactional
	Map<String, Object> createPlan(CatalogInputs.Item in, Actor actor) {
		if (plans.existsById(in.key())) {
			throw duplicate("plano");
		}
		Plan plan = new Plan(in.key(), in.name(), in.description(), in.monthlyPriceCents(),
				in.active() == null || in.active(), in.sortOrder() == null ? CatalogInputs.DEFAULT_SORT_ORDER : in.sortOrder());
		if (in.addonKeys() != null) {
			plan.replaceAddons(checkedAddons(in.addonKeys()));
		}
		if (in.features() != null) {
			plan.replaceFeatures(in.features());
		}
		save(plan);
		audit.record(AuditEntry.of("catalog.plan_created", actor.userId(), null, actor.ip())
				.withMetadata(created(plan.getKey(), plan.getName(), plan.getMonthlyPriceCents(), plan.isActive())));
		return view(plan);
	}

	@Transactional
	Map<String, Object> updatePlan(String key, CatalogInputs.Item in, Actor actor) {
		Plan plan = plans.findById(key).orElseThrow(() -> IdPath.notFound("Plano"));
		Map<String, Object> changes = new LinkedHashMap<>();
		String name = in.name() != null ? in.name() : plan.getName();
		String description = in.descriptionGiven() ? in.description() : plan.getDescription();
		int price = in.monthlyPriceCents() != null ? in.monthlyPriceCents() : plan.getMonthlyPriceCents();
		boolean active = in.active() != null ? in.active() : plan.isActive();
		int sortOrder = in.sortOrder() != null ? in.sortOrder() : plan.getSortOrder();
		scalarChanges(changes, plan.getName(), name, plan.getDescription(), description, plan.getMonthlyPriceCents(), price,
				plan.isActive(), active, plan.getSortOrder(), sortOrder);
		plan.edit(name, description, price, active, sortOrder);
		if (in.addonKeys() != null) {
			Set<String> next = checkedAddons(in.addonKeys());
			if (!new TreeSet<>(plan.getAddonKeys()).equals(new TreeSet<>(next))) {
				changes.put("addonKeys", Map.of("from", new TreeSet<>(plan.getAddonKeys()), "to", new TreeSet<>(next)));
			}
			plan.replaceAddons(next);
		}
		replaceFeaturesRecording(changes, plan.getFeatures(), in.features(), plan::replaceFeatures);
		finish("catalog.plan_updated", key, changes, actor);
		save(plan);
		return view(plan);
	}

	@Transactional
	Map<String, Object> createAddon(CatalogInputs.Item in, Actor actor) {
		if (addons.existsById(in.key())) {
			throw duplicate("complemento");
		}
		Addon addon = new Addon(in.key(), in.name(), in.description(), in.monthlyPriceCents(),
				in.active() == null || in.active(), in.sortOrder() == null ? CatalogInputs.DEFAULT_SORT_ORDER : in.sortOrder());
		if (in.features() != null) {
			addon.replaceFeatures(in.features());
		}
		addons.saveAndFlush(addon);
		audit.record(AuditEntry.of("catalog.addon_created", actor.userId(), null, actor.ip())
				.withMetadata(created(addon.getKey(), addon.getName(), addon.getMonthlyPriceCents(), addon.isActive())));
		return view(addon);
	}

	@Transactional
	Map<String, Object> updateAddon(String key, CatalogInputs.Item in, Actor actor) {
		Addon addon = addons.findById(key).orElseThrow(() -> IdPath.notFound("Complemento"));
		Map<String, Object> changes = new LinkedHashMap<>();
		String name = in.name() != null ? in.name() : addon.getName();
		String description = in.descriptionGiven() ? in.description() : addon.getDescription();
		int price = in.monthlyPriceCents() != null ? in.monthlyPriceCents() : addon.getMonthlyPriceCents();
		boolean active = in.active() != null ? in.active() : addon.isActive();
		int sortOrder = in.sortOrder() != null ? in.sortOrder() : addon.getSortOrder();
		scalarChanges(changes, addon.getName(), name, addon.getDescription(), description, addon.getMonthlyPriceCents(),
				price, addon.isActive(), active, addon.getSortOrder(), sortOrder);
		addon.edit(name, description, price, active, sortOrder);
		replaceFeaturesRecording(changes, addon.getFeatures(), in.features(), addon::replaceFeatures);
		finish("catalog.addon_updated", key, changes, actor);
		addons.saveAndFlush(addon);
		return view(addon);
	}

	private void save(Plan plan) {
		try {
			plans.saveAndFlush(plan);
		}
		catch (DataIntegrityViolationException e) {
			throw duplicate("plano");
		}
	}

	/** Cada chave precisa ser de um complemento que existe; o erro aponta para a posição na lista enviada. */
	private Set<String> checkedAddons(Set<String> keys) {
		FieldErrors errors = new FieldErrors();
		int i = 0;
		for (String key : keys) {
			if (!addons.existsById(key)) {
				errors.add("addonKeys[" + i + "]", "Complemento não encontrado");
			}
			i++;
		}
		errors.throwIfAny();
		return keys;
	}

	private void finish(String action, String key, Map<String, Object> changes, Actor actor) {
		if (changes.isEmpty()) {
			return;
		}
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("key", key);
		meta.put("changes", changes);
		audit.record(AuditEntry.of(action, actor.userId(), null, actor.ip()).withMetadata(meta));
	}

	private static void scalarChanges(Map<String, Object> changes, String oldName, String name, String oldDescription,
			String description, int oldPrice, int price, boolean oldActive, boolean active, int oldSort, int sort) {
		record(changes, "name", oldName, name);
		record(changes, "description", oldDescription, description);
		record(changes, "monthlyPriceCents", oldPrice, price);
		record(changes, "active", oldActive, active);
		record(changes, "sortOrder", oldSort, sort);
	}

	private static void record(Map<String, Object> changes, String field, Object from, Object to) {
		if (!java.util.Objects.equals(from, to)) {
			Map<String, Object> pair = new LinkedHashMap<>();
			pair.put("from", from);
			pair.put("to", to);
			changes.put(field, pair);
		}
	}

	private static void replaceFeaturesRecording(Map<String, Object> changes, List<FeatureGrant> current,
			List<FeatureGrant> next, java.util.function.Consumer<List<FeatureGrant>> replace) {
		if (next == null) {
			return;
		}
		List<String> before = describe(current);
		List<String> after = describe(next);
		if (!before.equals(after)) {
			changes.put("features", Map.of("from", before, "to", after));
		}
		replace.accept(next);
	}

	private static List<String> describe(List<FeatureGrant> grants) {
		return grants.stream().map(g -> g.getFeatureKey() + (g.getQuota() == null ? "" : ":" + g.getQuota())).sorted()
				.toList();
	}

	private static Map<String, Object> created(String key, String name, int price, boolean active) {
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("key", key);
		meta.put("name", name);
		meta.put("monthlyPriceCents", price);
		meta.put("active", active);
		return meta;
	}

	private static AppException duplicate(String what) {
		return new AppException(ErrorCode.CONFLICT, "Já existe um " + what + " com esta chave", HttpStatus.CONFLICT, null);
	}

	static Map<String, Object> view(Plan p) {
		Map<String, Object> out = common(p.getKey(), p.getName(), p.getDescription(), p.getMonthlyPriceCents(), p.isActive(),
				p.getSortOrder(), p.getFeatures());
		out.put("addonKeys", new TreeSet<>(p.getAddonKeys()));
		return out;
	}

	static Map<String, Object> view(Addon a) {
		return common(a.getKey(), a.getName(), a.getDescription(), a.getMonthlyPriceCents(), a.isActive(), a.getSortOrder(),
				a.getFeatures());
	}

	private static Map<String, Object> common(String key, String name, String description, int price, boolean active,
			int sortOrder, List<FeatureGrant> grants) {
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("key", key);
		out.put("name", name);
		out.put("description", description);
		out.put("monthlyPriceCents", price);
		out.put("active", active);
		out.put("sortOrder", sortOrder);
		List<Map<String, Object>> features = new ArrayList<>();
		for (FeatureGrant g : grants) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("key", g.getFeatureKey());
			item.put("quota", g.getQuota());
			features.add(item);
		}
		out.put("features", features);
		return out;
	}
}
