package com.rhrosa.automation.automation;

import com.rhrosa.automation.engine.Availability;
import com.rhrosa.automation.engine.TenantInfo;

/** O que o motor precisa da empresa, montado a partir de Tenant, TenantSettings e TenantModule. */
public record LoadedTenant(TenantInfo info, Availability.Rules rules, int inactivityTimeoutMinutes) {
}
