package com.rhrosa.automation.config;

import java.nio.file.Path;
import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Em desenvolvimento, expõe o {@code .env} da raiz do monorepo ao Spring. Entra por último, então a variável de
 * ambiente de verdade sempre vence. Sem o arquivo (produção), não faz nada.
 */
public class DotenvEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	static final String SOURCE_NAME = "dotenv";

	private final Path file;

	public DotenvEnvironmentPostProcessor() {
		this(Path.of("../../.env"));
	}

	DotenvEnvironmentPostProcessor(Path file) {
		this.file = file;
	}

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		Map<String, String> values = Dotenv.read(file);
		if (!values.isEmpty()) {
			environment.getPropertySources().addLast(new MapPropertySource(SOURCE_NAME, Map.copyOf(values)));
		}
	}

	/** Antes da leitura do application.yml, que usa variáveis como NODE_ENV. */
	@Override
	public int getOrder() {
		return Ordered.HIGHEST_PRECEDENCE;
	}
}
