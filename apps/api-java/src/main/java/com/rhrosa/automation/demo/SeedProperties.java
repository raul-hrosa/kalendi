package com.rhrosa.automation.demo;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Dados de desenvolvimento (SEED_ENABLED=true) e criação de administrador da plataforma (PLATFORM_ADMIN_*). As senhas
 * vêm só do ambiente, nunca da linha de comando. Variável vazia conta como ausente.
 */
@ConfigurationProperties("seed")
public record SeedProperties(boolean enabled, String adminPassword, String platformPassword, String platformAdminEmail,
		String platformAdminName, String platformAdminPassword) {

	public SeedProperties {
		adminPassword = blankToNull(adminPassword);
		platformPassword = blankToNull(platformPassword);
		platformAdminEmail = blankToNull(platformAdminEmail);
		platformAdminName = blankToNull(platformAdminName);
		platformAdminPassword = blankToNull(platformAdminPassword);
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value;
	}
}
