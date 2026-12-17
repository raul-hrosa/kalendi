package com.rhrosa.automation.google;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.AssertTrue;

/**
 * Credenciais do Google (Agenda e Meet). Opcionais: sem elas o Meet automático fica indisponível. Variável vazia
 * conta como ausente. As URLs têm o valor real como padrão; só os testes as trocam.
 */
@Validated
@ConfigurationProperties("google")
public record GoogleProperties(String clientId, String clientSecret, String redirectUri, String authUrl, String tokenUrl,
		String revokeUrl, String eventsUrl) {

	public GoogleProperties {
		clientId = blankTo(clientId, null);
		clientSecret = blankTo(clientSecret, null);
		redirectUri = blankTo(redirectUri, null);
		authUrl = blankTo(authUrl, "https://accounts.google.com/o/oauth2/v2/auth");
		tokenUrl = blankTo(tokenUrl, "https://oauth2.googleapis.com/token");
		revokeUrl = blankTo(revokeUrl, "https://oauth2.googleapis.com/revoke");
		eventsUrl = blankTo(eventsUrl, "https://www.googleapis.com/calendar/v3/calendars/primary/events");
	}

	private static String blankTo(String value, String fallback) {
		return value == null || value.isBlank() ? fallback : value.strip();
	}

	public boolean configured() {
		return clientId != null && clientSecret != null && redirectUri != null;
	}

	@AssertTrue(message = "GOOGLE_CLIENT_ID, GOOGLE_CLIENT_SECRET e GOOGLE_REDIRECT_URI precisam vir juntos")
	public boolean isAllOrNone() {
		int set = (clientId != null ? 1 : 0) + (clientSecret != null ? 1 : 0) + (redirectUri != null ? 1 : 0);
		return set == 0 || set == 3;
	}
}
