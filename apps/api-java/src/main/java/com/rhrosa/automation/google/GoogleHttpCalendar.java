package com.rhrosa.automation.google;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cliente do Google sobre o {@code HttpClient} do JDK, sem a biblioteca oficial (servidor pequeno). */
public class GoogleHttpCalendar implements GoogleCalendar {

	private static final String SCOPES = "https://www.googleapis.com/auth/calendar.events openid email";
	/** Renova o token de acesso um pouco antes de vencer. */
	private static final Duration SAFETY = Duration.ofMinutes(5);
	private static final Duration TIMEOUT = Duration.ofSeconds(10);
	private static final String EVENT_TITLE = "Sessão";
	private static final Pattern RATE_LIMIT = Pattern.compile("rateLimit|quota", Pattern.CASE_INSENSITIVE);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private record Access(String token, long expiresAtMillis) {
	}

	private record Answer(int status, String body) {
		JsonNode json() {
			try {
				return JSON.readTree(body == null || body.isBlank() ? "{}" : body);
			}
			catch (RuntimeException e) {
				return JSON.createObjectNode();
			}
		}
	}

	private final GoogleProperties props;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
	/** Token de acesso por refresh token, só em memória. */
	private final Map<String, Access> access = new ConcurrentHashMap<>();

	public GoogleHttpCalendar(GoogleProperties props) {
		this.props = props;
	}

	@Override
	public String buildAuthUrl(String state) {
		Map<String, String> q = new LinkedHashMap<>();
		q.put("client_id", props.clientId());
		q.put("redirect_uri", props.redirectUri());
		q.put("response_type", "code");
		q.put("scope", SCOPES);
		q.put("access_type", "offline");
		q.put("prompt", "consent");
		q.put("include_granted_scopes", "true");
		q.put("state", state);
		return props.authUrl() + "?" + form(q);
	}

	@Override
	public Identity exchangeCode(String code) {
		Map<String, String> body = new LinkedHashMap<>();
		body.put("code", code);
		body.put("client_id", props.clientId());
		body.put("client_secret", props.clientSecret());
		body.put("redirect_uri", props.redirectUri());
		body.put("grant_type", "authorization_code");
		JsonNode data = checked(send("POST", props.tokenUrl(), "application/x-www-form-urlencoded", form(body), null)).json();
		String refresh = data.path("refresh_token").asString("");
		String email = emailOf(data.path("id_token").asString(""));
		if (refresh.isEmpty() || email == null) {
			throw new AuthRevoked("O Google não devolveu o acesso necessário");
		}
		return new Identity(refresh, email);
	}

	@Override
	public Created createMeetEvent(String refreshToken, When when, String requestId) {
		Map<String, Object> event = slot(when);
		event.put("summary", EVENT_TITLE);
		event.put("conferenceData", Map.of("createRequest", Map.of("requestId", requestId, "conferenceSolutionKey",
				Map.of("type", "hangoutsMeet"))));
		JsonNode data = api(refreshToken, "POST", props.eventsUrl() + "?conferenceDataVersion=1", event, false, false).json();
		String id = data.path("id").asString("");
		String link = data.path("hangoutLink").asString("");
		if (id.isEmpty() || link.isEmpty()) {
			throw new Temporary("O Google ainda não devolveu o link do Meet");
		}
		return new Created(id, link);
	}

	@Override
	public void moveEvent(String refreshToken, String eventId, When when) {
		api(refreshToken, "PATCH", eventUrl(eventId), slot(when), true, false);
	}

	@Override
	public void deleteEvent(String refreshToken, String eventId) {
		api(refreshToken, "DELETE", eventUrl(eventId), null, false, true);
	}

	@Override
	public void revoke(String refreshToken) {
		access.remove(refreshToken);
		try {
			send("POST", props.revokeUrl(), "application/x-www-form-urlencoded", form(Map.of("token", refreshToken)), null);
		}
		catch (RuntimeException e) {
			// revogar é um favor ao usuário: se falhar, a conexão local é apagada do mesmo jeito
		}
	}

	private String eventUrl(String eventId) {
		return props.eventsUrl() + "/" + URLEncoder.encode(eventId, StandardCharsets.UTF_8).replace("+", "%20");
	}

	private static Map<String, Object> slot(When when) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("start", Map.of("dateTime", when.startsAt().toString(), "timeZone", when.timezone()));
		m.put("end", Map.of("dateTime", when.endsAt().toString(), "timeZone", when.timezone()));
		return m;
	}

	private String accessToken(String refreshToken) {
		Access cached = access.get(refreshToken);
		if (cached != null && cached.expiresAtMillis() - SAFETY.toMillis() > System.currentTimeMillis()) {
			return cached.token();
		}
		Map<String, String> body = new LinkedHashMap<>();
		body.put("refresh_token", refreshToken);
		body.put("client_id", props.clientId());
		body.put("client_secret", props.clientSecret());
		body.put("grant_type", "refresh_token");
		JsonNode data = checked(send("POST", props.tokenUrl(), "application/x-www-form-urlencoded", form(body), null)).json();
		String token = data.path("access_token").asString("");
		if (token.isEmpty()) {
			throw new AuthRevoked("O Google não devolveu o token de acesso");
		}
		access.put(refreshToken, new Access(token, System.currentTimeMillis() + data.path("expires_in").asLong(3600) * 1000));
		return token;
	}

	private Answer api(String refreshToken, String method, String url, Object body, boolean goneIs404, boolean okOnGone) {
		String token = accessToken(refreshToken);
		Answer answer = send(method, url, body == null ? null : "application/json", body == null ? null : toJson(body), token);
		if (answer.status() == 404 || answer.status() == 410) {
			if (okOnGone) {
				return answer;
			}
			if (goneIs404) {
				throw new EventGone("Evento não encontrado no Google");
			}
		}
		if (answer.status() == 401) {
			access.remove(refreshToken);
			throw new AuthRevoked("O Google recusou o acesso");
		}
		return checked(answer);
	}

	private Answer send(String method, String url, String contentType, String body, String bearer) {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url)).timeout(TIMEOUT);
		if (bearer != null) {
			request.header("Authorization", "Bearer " + bearer);
		}
		if (contentType != null) {
			request.header("Content-Type", contentType);
		}
		request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
		try {
			HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
			return new Answer(response.statusCode(), response.body());
		}
		catch (IOException e) {
			throw new Temporary("Falha de rede com o Google: " + e.getClass().getSimpleName());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new Temporary("Chamada ao Google interrompida");
		}
	}

	private static Answer checked(Answer answer) {
		int status = answer.status();
		if (status / 100 == 2) {
			return answer;
		}
		String text = answer.body() == null ? "" : answer.body();
		if (status == 429 || status >= 500) {
			throw new Temporary("Google respondeu " + status);
		}
		if (status == 403 && RATE_LIMIT.matcher(text).find()) {
			throw new Temporary("Limite de uso do Google");
		}
		if (text.contains("invalid_grant") || status == 401 || status == 403) {
			throw new AuthRevoked("O Google recusou o acesso");
		}
		throw new Temporary("Google respondeu " + status);
	}

	private static String form(Map<String, String> fields) {
		StringBuilder out = new StringBuilder();
		fields.forEach((k, v) -> {
			if (!out.isEmpty()) {
				out.append('&');
			}
			out.append(URLEncoder.encode(k, StandardCharsets.UTF_8)).append('=').append(URLEncoder.encode(v, StandardCharsets.UTF_8));
		});
		return out.toString();
	}

	private static String toJson(Object value) {
		return JSON.writeValueAsString(value);
	}

	private static String emailOf(String idToken) {
		try {
			String[] parts = idToken.split("\\.");
			if (parts.length < 2) {
				return null;
			}
			JsonNode payload = JSON.readTree(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
			return payload.path("email").isString() ? payload.path("email").asString() : null;
		}
		catch (RuntimeException e) {
			return null;
		}
	}
}
