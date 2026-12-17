package com.rhrosa.automation.auth;

import java.util.List;

import org.springframework.http.HttpMethod;
import org.springframework.util.AntPathMatcher;

/** Fonte única do modo de autenticação por rota; o que não está listado exige token e empresa ativa. */
public final class RouteModes {

	private record Rule(HttpMethod method, String pattern, AuthMode mode) {
	}

	private static final String API = "/api/v1";

	private static final List<Rule> RULES = List.of(
			new Rule(HttpMethod.GET, API + "/health", AuthMode.PUBLIC),
			new Rule(HttpMethod.POST, API + "/auth/login", AuthMode.PUBLIC),
			new Rule(HttpMethod.POST, API + "/auth/logout", AuthMode.PUBLIC),
			new Rule(null, API + "/public/**", AuthMode.PUBLIC),
			// o simulador tem token e segredo próprios (SimulatorService.authenticate), não o JWT do painel
			new Rule(null, API + "/simulator/**", AuthMode.PUBLIC),
			new Rule(null, API + "/channels/whatsapp/webhook", AuthMode.PUBLIC),
			// o Asaas se identifica pelo cabeçalho asaas-access-token (BillingService.isValidWebhookToken)
			new Rule(HttpMethod.POST, API + "/billing/webhook", AuthMode.PUBLIC),
			new Rule(HttpMethod.POST, API + "/auth/signup", AuthMode.PUBLIC),
			new Rule(HttpMethod.POST, API + "/auth/verify-email", AuthMode.PUBLIC),
			new Rule(HttpMethod.POST, API + "/auth/forgot-password", AuthMode.PUBLIC),
			new Rule(HttpMethod.GET, API + "/auth/invites/*", AuthMode.PUBLIC),
			new Rule(HttpMethod.POST, API + "/auth/invites/*/accept", AuthMode.PUBLIC),
			new Rule(HttpMethod.GET, API + "/auth/me", AuthMode.SESSION),
			new Rule(HttpMethod.POST, API + "/auth/switch-tenant", AuthMode.SESSION),
			new Rule(HttpMethod.POST, API + "/auth/support-session/end", AuthMode.SESSION),
			new Rule(null, API + "/platform/**", AuthMode.PLATFORM));

	private static final AntPathMatcher MATCHER = new AntPathMatcher();

	private RouteModes() {
	}

	public static AuthMode of(String method, String path) {
		for (Rule rule : RULES) {
			boolean methodOk = rule.method() == null || rule.method().name().equalsIgnoreCase(method);
			if (methodOk && MATCHER.match(rule.pattern(), path)) {
				return rule.mode();
			}
		}
		return AuthMode.TENANT;
	}
}
