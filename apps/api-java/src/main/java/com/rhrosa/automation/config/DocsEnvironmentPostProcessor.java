package com.rhrosa.automation.config;

import java.util.Map;

import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.core.Ordered;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

/**
 * Liga ou desliga o springdoc pela mesma regra de AppProperties.docsOn. DOCS_ENABLED em branco (como no
 * .env.example) conta como ausente: fora de produção a documentação fica ligada, em produção desligada.
 */
public class DocsEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

	@Override
	public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
		String nodeEnv = environment.getProperty("app.node-env", "development");
		String raw = environment.getProperty("app.docs-enabled");
		Boolean explicit = raw == null || raw.isBlank() ? null : Boolean.parseBoolean(raw.trim());
		boolean on = AppProperties.docsOn(nodeEnv, explicit);
		environment.getPropertySources().addFirst(new MapPropertySource("docsSwitch",
				Map.of("springdoc.api-docs.enabled", on, "springdoc.swagger-ui.enabled", on)));
	}

	@Override
	public int getOrder() {
		return Ordered.LOWEST_PRECEDENCE;
	}
}
