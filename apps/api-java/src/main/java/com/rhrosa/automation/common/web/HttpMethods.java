package com.rhrosa.automation.common.web;

import java.util.Set;

/** Métodos HTTP que mudam estado e podem trazer corpo. */
final class HttpMethods {

	static final Set<String> WITH_BODY = Set.of("POST", "PUT", "PATCH", "DELETE");

	private HttpMethods() {
	}
}
