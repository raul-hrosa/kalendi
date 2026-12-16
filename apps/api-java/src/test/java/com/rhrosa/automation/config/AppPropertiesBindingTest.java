package com.rhrosa.automation.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class AppPropertiesBindingTest {

	@Configuration
	@EnableConfigurationProperties(AppProperties.class)
	static class Config {
	}

	private final ApplicationContextRunner runner = new ApplicationContextRunner().withUserConfiguration(Config.class)
			.withPropertyValues("app.node-env=development", "app.web-origin=http://localhost:3000",
					"app.database-url=postgresql://u:p@h/d");

	@Test
	void startupFailsListingEverySecretProblem() {
		runner.withPropertyValues("app.jwt-secret=", "app.simulator-jwt-secret=curto").run(ctx -> {
			assertThat(ctx).hasFailed();
			assertThat(ctx.getStartupFailure()).hasStackTraceContaining("JWT_SECRET")
					.hasStackTraceContaining("SIMULATOR_JWT_SECRET");
		});
	}

	@Test
	void startsWithValidSecrets() {
		runner.withPropertyValues("app.jwt-secret=" + "a".repeat(32), "app.simulator-jwt-secret=" + "b".repeat(32))
				.run(ctx -> assertThat(ctx).hasNotFailed());
	}
}
