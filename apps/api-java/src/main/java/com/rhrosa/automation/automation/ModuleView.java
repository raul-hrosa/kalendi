package com.rhrosa.automation.automation;

import java.util.List;

/** Um módulo da empresa, como o painel mostra (contrato moduleViewSchema). */
public record ModuleView(String key, String label, boolean enabled, int sortOrder, List<ModuleCatalog.Page> adminPages) {
}
