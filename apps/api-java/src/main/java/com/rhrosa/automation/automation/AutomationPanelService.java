package com.rhrosa.automation.automation;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.common.tenant.TenantContext;
import com.rhrosa.automation.engine.ModuleKey;
import com.rhrosa.automation.tenant.TenantModule;
import com.rhrosa.automation.tenant.TenantModuleRepository;

/** Execuções (depuração) e módulos da empresa (spec 7.7). */
@Service
public class AutomationPanelService {

	/** Módulo sem linha própria vai para o fim da lista, na ordem em que o motor os conhece. */
	private static final int UNLISTED_SORT_ORDER = 100;

	private final AutomationExecutionRepository executions;
	private final AutomationEventRepository events;
	private final TenantModuleRepository modules;

	AutomationPanelService(AutomationExecutionRepository executions, AutomationEventRepository events,
			TenantModuleRepository modules) {
		this.executions = executions;
		this.events = events;
		this.modules = modules;
	}

	/** Mais recentes primeiro, cada uma com as mudanças de etapa em ordem (duas consultas, não uma por execução). */
	@Transactional(readOnly = true)
	public List<ExecutionDetail> executions(UUID conversationId, int limit) {
		List<AutomationExecution> rows = executions.findRecent(conversationId != null,
				conversationId == null ? new UUID(0, 0) : conversationId, PageRequest.ofSize(limit));
		Map<UUID, List<AutomationEvent>> byExecution = rows.isEmpty() ? Map.of()
				: events.findByExecutionIdInOrderByCreatedAtAsc(rows.stream().map(AutomationExecution::getId).toList())
						.stream().collect(Collectors.groupingBy(AutomationEvent::getExecutionId));
		return rows.stream().map(e -> ExecutionDetail.of(e, byExecution.getOrDefault(e.getId(), List.of()))).toList();
	}

	/** Todos os módulos conhecidos, ligados primeiro, na ordem do menu. Só leitura. */
	@Transactional(readOnly = true)
	public List<ModuleView> modules() {
		Map<String, TenantModule> byKey = modules.findOf(TenantContext.required()).stream()
				.collect(Collectors.toMap(TenantModule::getModuleKey, m -> m));
		ModuleKey[] known = ModuleKey.values();
		java.util.ArrayList<ModuleView> items = new java.util.ArrayList<>();
		for (int index = 0; index < known.length; index++) {
			ModuleKey key = known[index];
			TenantModule row = byKey.get(key.key());
			var info = ModuleCatalog.of(key);
			items.add(new ModuleView(key.key(), info.label(), row != null && row.isEnabled(),
					row != null ? row.getSortOrder() : UNLISTED_SORT_ORDER + index, info.adminPages()));
		}
		items.sort(Comparator.comparing((ModuleView m) -> !m.enabled()).thenComparingInt(ModuleView::sortOrder));
		return items;
	}
}
