package com.rhrosa.automation.config;

import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Traduz app.database-url (formato postgresql://...) para spring.datasource.*. Fica de fora quando
 * spring.datasource.url já foi definida (e o @ServiceConnection do Testcontainers tem precedência).
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		String url = environment.getProperty("app.database-url");
		if (url == null || url.isBlank() || environment.getProperty("spring.datasource.url") != null) {
			return;
		}
		var parsed = DatabaseUrlParser.parse(url);
		environment.getPropertySources().addLast(new MapPropertySource("databaseUrl", Map.of(
				"spring.datasource.url", parsed.jdbcUrl(),
				"spring.datasource.username", parsed.username(),
				"spring.datasource.password", parsed.password())));
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}
}
