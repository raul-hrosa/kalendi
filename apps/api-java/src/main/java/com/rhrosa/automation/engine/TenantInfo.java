package com.rhrosa.automation.engine;

import java.time.ZoneId;
import java.util.List;

/** O que o motor sabe da empresa. Montado pelo runner a partir de Tenant, TenantSettings e TenantModule. */
public record TenantInfo(String name, ZoneId timezone, Vocabulary vocabulary, BotMessages messages,
		BusinessHours businessHours, List<ModuleKey> modules) {
}
