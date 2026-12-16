package com.rhrosa.automation.config;

import java.net.URI;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Variáveis de ambiente da API (mesmos nomes do .env.example), validadas na subida. */
@Validated
@ConfigurationProperties("app")
public record AppProperties(
		@Pattern(regexp = "development|test|production",
				message = "NODE_ENV precisa ser development, test ou production") String nodeEnv,
		@NotNull URI webOrigin,
		@Min(0) int trustProxyHops,
		@Size(min = 32, message = "JWT_SECRET precisa de pelo menos 32 caracteres") String jwtSecret,
		@Size(min = 32, message = "SIMULATOR_JWT_SECRET precisa de pelo menos 32 caracteres") String simulatorJwtSecret,
		Boolean docsEnabled,
		@NotBlank String databaseUrl) {

	public boolean production() {
		return isProduction(nodeEnv);
	}

	private static boolean isProduction(String nodeEnv) {
		return "production".equals(nodeEnv);
	}

	/** Documentação em /api/docs: o que foi pedido em DOCS_ENABLED ou, sem pedido, fora de produção. */
	public boolean docsOn() {
		return docsOn(nodeEnv, docsEnabled);
	}

	/** Regra única (também usada para ligar o springdoc): DOCS_ENABLED explícito vence; sem ele, só fora de produção. */
	public static boolean docsOn(String nodeEnv, Boolean docsEnabled) {
		return docsEnabled != null ? docsEnabled : !isProduction(nodeEnv);
	}

	@AssertTrue(message = "SIMULATOR_JWT_SECRET precisa ser diferente de JWT_SECRET em produção")
	public boolean isSimulatorSecretDistinctInProduction() {
		return !production() || jwtSecret == null || !jwtSecret.equals(simulatorJwtSecret);
	}
}
