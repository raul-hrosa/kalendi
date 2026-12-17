package com.rhrosa.automation.demo;

import java.util.Arrays;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** Empresas cujo histórico pode ser restaurado pelo painel (POST /demo/reset). Numa empresa real apagaria os dados. */
@ConfigurationProperties("demo")
public record DemoProperties(String tenantSlugs) {

	public static final String DEFAULT_SLUGS = "clinica-saude,studio-bella";

	public DemoProperties {
		tenantSlugs = tenantSlugs == null || tenantSlugs.isBlank() ? DEFAULT_SLUGS : tenantSlugs;
	}

	public List<String> slugs() {
		return Arrays.stream(tenantSlugs.split(",")).map(String::strip).filter(s -> !s.isEmpty()).toList();
	}
}
