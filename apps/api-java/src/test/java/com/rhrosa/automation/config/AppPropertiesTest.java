package com.rhrosa.automation.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;

class AppPropertiesTest {

	private static final String SECRET_A = "a".repeat(32);
	private static final String SECRET_B = "b".repeat(32);

	private static AppProperties props(String nodeEnv, String jwt, String simulator, Boolean docs) {
		return new AppProperties(nodeEnv, URI.create("http://localhost:3000"), 0, jwt, simulator, docs,
				"postgresql://u:p@h/d");
	}

	private static String messages(AppProperties p) {
		try (var factory = Validation.buildDefaultValidatorFactory()) {
			Set<ConstraintViolation<AppProperties>> violations = factory.getValidator().validate(p);
			return violations.stream().map(v -> v.getPropertyPath() + ": " + v.getMessage())
					.sorted().collect(Collectors.joining("\n"));
		}
	}

	@Test
	void jwtSecretShorterThan32Fails() {
		assertThat(messages(props("development", "curto", SECRET_B, null))).contains("JWT_SECRET");
	}

	@Test
	void productionRejectsEqualSecrets() {
		assertThat(messages(props("production", SECRET_A, SECRET_A, null))).contains("SIMULATOR_JWT_SECRET");
	}

	@Test
	void developmentAllowsEqualSecrets() {
		assertThat(messages(props("development", SECRET_A, SECRET_A, null))).isEmpty();
	}

	@Test
	void docsOnDefaultsToNotProduction() {
		assertThat(props("development", SECRET_A, SECRET_B, null).docsOn()).isTrue();
		assertThat(props("production", SECRET_A, SECRET_B, null).docsOn()).isFalse();
		assertThat(props("production", SECRET_A, SECRET_B, true).docsOn()).isTrue();
		assertThat(props("development", SECRET_A, SECRET_B, false).docsOn()).isFalse();
	}

	@Test
	void unknownNodeEnvFails() {
		for (String typo : new String[] { "prod", "Production", "staging", "" }) {
			assertThat(messages(props(typo, SECRET_A, SECRET_B, null))).as(typo).contains("NODE_ENV");
		}
		for (String ok : new String[] { "development", "test", "production" }) {
			assertThat(messages(props(ok, SECRET_A, SECRET_B, null))).as(ok).isEmpty();
		}
	}

	@Test
	void reportsAllProblemsAtOnce() {
		var text = messages(props("development", "x", "y", null));

		assertThat(text).contains("JWT_SECRET").contains("SIMULATOR_JWT_SECRET");
	}
}
