package com.rhrosa.automation.auth;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public record SwitchTenantRequest(@NotNull UUID tenantId) {
}
