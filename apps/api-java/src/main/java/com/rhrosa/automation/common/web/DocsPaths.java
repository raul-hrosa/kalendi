package com.rhrosa.automation.common.web;

import java.util.Arrays;
import java.util.stream.Stream;

/** Onde vive a documentação (Swagger UI + OpenAPI). Fonte única para regras de acesso e de cabeçalhos. */
public final class DocsPaths {

	private static final String[] PREFIXES = { "/api/docs", "/api/swagger-ui", "/swagger-ui", "/webjars" };

	private DocsPaths() {
	}

	/** Padrões Ant para as regras de autorização: cada prefixo e tudo abaixo dele. */
	public static String[] antPatterns() {
		return Arrays.stream(PREFIXES).flatMap(prefix -> Stream.of(prefix, prefix + "/**"))
				.toArray(String[]::new);
	}

	public static boolean matches(String uri) {
		return Arrays.stream(PREFIXES).anyMatch(uri::startsWith);
	}
}
