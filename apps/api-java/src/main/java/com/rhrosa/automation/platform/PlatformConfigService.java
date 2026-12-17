package com.rhrosa.automation.platform;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.audit.AuditEntry;
import com.rhrosa.automation.audit.AuditService;
import com.rhrosa.automation.common.time.Iso;
import com.rhrosa.automation.common.web.IdPath;
import com.rhrosa.automation.conversations.ChannelAccount;
import com.rhrosa.automation.conversations.ChannelAccountRepository;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.tenant.TenantModule;
import com.rhrosa.automation.tenant.TenantModuleRepository;
import com.rhrosa.automation.tenant.TenantRepository;
import com.rhrosa.automation.tenant.TenantSettingsRepository;

/** Canais e módulos de uma empresa no console (spec 16.3). */
@Service
class PlatformConfigService {

	/** O que ligar muda para a empresa. */
	private static final Map<ModuleKey, String> DESCRIPTIONS = Map.of(ModuleKey.SCHEDULING,
			"Agendamento pelo bot, com serviços, horários livres e páginas de Agendamentos e Serviços.", ModuleKey.FAQ,
			"Perguntas frequentes no menu do bot, por lista e por palavra-chave.");
	private static final Map<ModuleKey, String> LABELS = Map.of(ModuleKey.SCHEDULING, "Agendamento", ModuleKey.FAQ,
			"Perguntas frequentes");
	private static final int UNCONFIGURED_ORDER = 100;

	private final TenantRepository tenants;
	private final TenantSettingsRepository settings;
	private final ChannelAccountRepository channels;
	private final TenantModuleRepository modules;
	private final AuditService audit;

	PlatformConfigService(TenantRepository tenants, TenantSettingsRepository settings,
			ChannelAccountRepository channels, TenantModuleRepository modules, AuditService audit) {
		this.tenants = tenants;
		this.settings = settings;
		this.channels = channels;
		this.modules = modules;
		this.audit = audit;
	}

	// ───────────── canais ─────────────

	Map<String, Object> channels(UUID tenantId) {
		var tenant = tenants.findById(tenantId).orElseThrow(() -> IdPath.notFound("Empresa"));
		Map<String, Object> out = new LinkedHashMap<>();
		out.put("simulator", PlatformTenantsService.simulator(tenant, settings.findById(tenantId).orElse(null)));
		out.put("accounts", channels.findByTenantIdOrderByCreatedAtAsc(tenantId).stream()
				.map(PlatformTenantsService::channel).toList());
		out.put("whatsappSignupAvailable", false);
		return out;
	}

	@Transactional
	Map<String, Object> updateChannel(UUID tenantId, UUID channelId, boolean active, Actor actor) {
		ChannelAccount channel = channels.findByIdAndTenantId(channelId, tenantId)
				.orElseThrow(() -> IdPath.notFound("Canal"));
		if (channel.isActive() != active) {
			channel.setActive(active);
			Map<String, Object> meta = new LinkedHashMap<>();
			meta.put("channelId", channelId.toString());
			meta.put("channelType", channel.getChannelType().name());
			meta.put("active", active);
			audit.record(AuditEntry.of("channel.updated", actor.userId(), tenantId, actor.ip()).withMetadata(meta));
		}
		return channels(tenantId);
	}

	// ───────────── módulos ─────────────

	Map<String, Object> modules(UUID tenantId) {
		if (!tenants.existsById(tenantId)) {
			throw IdPath.notFound("Empresa");
		}
		Map<String, TenantModule> rows = new LinkedHashMap<>();
		modules.findOf(tenantId).forEach(m -> rows.put(m.getModuleKey(), m));
		List<Map<String, Object>> items = new ArrayList<>();
		for (ModuleKey key : ModuleKey.values()) {
			TenantModule row = rows.get(key.key());
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("key", key.key());
			item.put("label", LABELS.get(key));
			item.put("description", DESCRIPTIONS.get(key));
			item.put("enabled", row != null && row.isEnabled());
			item.put("sortOrder", row != null ? row.getSortOrder() : UNCONFIGURED_ORDER + key.ordinal());
			item.put("config", row != null ? row.getConfig() : Map.of());
			item.put("configured", row != null);
			item.put("updatedAt", row == null || row.getUpdatedAt() == null ? null : Iso.format(row.getUpdatedAt()));
			items.add(item);
		}
		items.sort(Comparator.comparingInt(i -> (Integer) i.get("sortOrder")));
		return Map.of("items", items);
	}

	/** {@code change}: só o que veio no corpo; o módulo ainda não configurado nasce ligado, na ordem do catálogo. */
	@Transactional
	Map<String, Object> updateModule(UUID tenantId, ModuleKey key, PlatformInputs.ModuleChange change, Actor actor) {
		if (!tenants.existsById(tenantId)) {
			throw IdPath.notFound("Empresa");
		}
		TenantModule current = modules.findOne(tenantId, key.key()).orElse(null);
		Map<String, Object> meta = new LinkedHashMap<>();
		meta.put("module", key.key());
		if (change.enabled() != null) {
			meta.put("enabled", change.enabled());
		}
		if (change.sortOrder() != null) {
			meta.put("sortOrder", change.sortOrder());
		}
		if (change.config() != null) {
			meta.put("config", change.config());
		}
		if (current == null) {
			modules.save(new TenantModule(tenantId, key.key(), change.enabled() == null || change.enabled(),
					change.sortOrder() != null ? change.sortOrder() : key.ordinal(),
					change.config() != null ? change.config() : Map.of()));
		}
		else {
			meta.put("previous", Map.of("enabled", current.isEnabled(), "sortOrder", current.getSortOrder()));
			if (change.enabled() != null) {
				current.setEnabled(change.enabled());
			}
			if (change.sortOrder() != null) {
				current.setSortOrder(change.sortOrder());
			}
			if (change.config() != null) {
				current.setConfig(change.config());
			}
		}
		audit.record(AuditEntry.of("module.updated", actor.userId(), tenantId, actor.ip()).withMetadata(meta));
		modules.flush();
		return modules(tenantId);
	}
}
