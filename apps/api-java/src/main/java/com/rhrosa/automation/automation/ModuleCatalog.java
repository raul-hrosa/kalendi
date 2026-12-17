package com.rhrosa.automation.automation;

import java.util.List;
import java.util.Map;

import com.rhrosa.automation.engine.ModuleKey;

/** Rótulo e páginas do painel de cada módulo (spec 5.0, adminPages). */
final class ModuleCatalog {

	record Page(String path, String label) {
	}

	record Info(String label, List<Page> adminPages) {
	}

	private static final Map<ModuleKey, Info> INFO = Map.of(
			ModuleKey.SCHEDULING, new Info("Agendamento",
					List.of(new Page("/appointments", "Agendamentos"), new Page("/services", "Serviços"))),
			ModuleKey.FAQ, new Info("Perguntas frequentes", List.of(new Page("/faq", "Perguntas frequentes"))));

	private ModuleCatalog() {
	}

	static Info of(ModuleKey key) {
		return INFO.get(key);
	}
}
