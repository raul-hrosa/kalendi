package com.rhrosa.automation.google;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.rhrosa.automation.google.GoogleCalendar.AuthRevoked;
import com.rhrosa.automation.google.GoogleCalendar.EventGone;
import com.rhrosa.automation.google.GoogleCalendar.Temporary;
import com.rhrosa.automation.google.GoogleCalendar.When;
import com.rhrosa.automation.support.GoogleApiStub;

class GoogleHttpCalendarTest {

	private static final When WHEN = new When(Instant.parse("2026-12-21T13:00:00Z"), Instant.parse("2026-12-21T13:50:00Z"),
			"America/Sao_Paulo");

	@BeforeEach
	void clean() {
		GoogleApiStub.reset();
	}

	private static GoogleHttpCalendar calendar() {
		String base = GoogleApiStub.url();
		return new GoogleHttpCalendar(new GoogleProperties("client-id", "client-secret", "http://api/callback", base + "/auth",
				base + "/token", base + "/revoke", base + "/events"));
	}

	private static Map<String, String> form(String body) {
		return Stream.of(body.split("&")).map(p -> p.split("=", 2)).collect(Collectors.toMap(p -> p[0],
				p -> URLDecoder.decode(p.length > 1 ? p[1] : "", StandardCharsets.UTF_8)));
	}

	@Test
	void theConsentUrlAsksForOfflineAccessAndCarriesTheState() {
		URI url = URI.create(calendar().buildAuthUrl("estado-123"));
		assertThat(url.getPath()).isEqualTo("/auth");
		Map<String, String> q = form(url.getRawQuery());
		assertThat(q).containsEntry("client_id", "client-id").containsEntry("redirect_uri", "http://api/callback")
				.containsEntry("response_type", "code").containsEntry("access_type", "offline")
				.containsEntry("prompt", "consent").containsEntry("state", "estado-123");
		assertThat(q.get("scope")).contains("https://www.googleapis.com/auth/calendar.events").contains("openid").contains("email");
	}

	@Test
	void exchangingTheCodeReturnsTheRefreshTokenAndTheGoogleEmail() {
		GoogleApiStub.googleEmail = "ana@gmail.com";
		var identity = calendar().exchangeCode("codigo-1");
		assertThat(identity.googleEmail()).isEqualTo("ana@gmail.com");
		assertThat(identity.refreshToken()).startsWith("rt-");
		var call = GoogleApiStub.calls("POST", "/token").get(0);
		assertThat(call.contentType()).startsWith("application/x-www-form-urlencoded");
		assertThat(form(call.body())).containsEntry("code", "codigo-1").containsEntry("client_secret", "client-secret")
				.containsEntry("grant_type", "authorization_code").containsEntry("redirect_uri", "http://api/callback");
	}

	@Test
	void aMissingRefreshTokenOrEmailMeansTheAccessWasNotGranted() {
		GoogleApiStub.script("POST", "/token", 200, "{\"access_token\":\"x\"}");
		assertThatThrownBy(() -> calendar().exchangeCode("c")).isInstanceOf(AuthRevoked.class);
	}

	@Test
	void createsAnEventWithAMeetRequestAndReturnsTheLink() {
		var created = calendar().createMeetEvent("rt-1", WHEN, "req-1");
		assertThat(created.eventId()).startsWith("evt-");
		assertThat(created.meetUrl()).startsWith("https://meet.google.com/");
		var call = GoogleApiStub.calls("POST", "/events").get(0);
		assertThat(call.query()).contains("conferenceDataVersion=1");
		assertThat(call.authorization()).startsWith("Bearer at-");
		assertThat(call.body()).contains("\"summary\":\"Sessão\"").contains("\"requestId\":\"req-1\"")
				.contains("\"type\":\"hangoutsMeet\"").contains("\"dateTime\":\"2026-12-21T13:00:00Z\"")
				.contains("\"timeZone\":\"America/Sao_Paulo\"");
	}

	@Test
	void theAccessTokenIsReusedUntilItIsAboutToExpire() {
		var calendar = calendar();
		calendar.createMeetEvent("rt-1", WHEN, "a");
		calendar.createMeetEvent("rt-1", WHEN, "b");
		assertThat(GoogleApiStub.calls("POST", "/token")).hasSize(1);
		calendar.createMeetEvent("rt-2", WHEN, "c");
		assertThat(GoogleApiStub.calls("POST", "/token")).hasSize(2);
	}

	@Test
	void anEventWithoutAMeetLinkIsATemporaryFailure() {
		GoogleApiStub.script("POST", "/events", 200, "{\"id\":\"evt-1\"}");
		assertThatThrownBy(() -> calendar().createMeetEvent("rt-1", WHEN, "a")).isInstanceOf(Temporary.class);
	}

	@Test
	void movesAnEventByPatchingItsTimes() {
		calendar().moveEvent("rt-1", "evt-1", WHEN);
		var call = GoogleApiStub.calls("PATCH", "/events/").get(0);
		assertThat(call.path()).isEqualTo("/events/evt-1");
		assertThat(call.body()).contains("\"dateTime\":\"2026-12-21T13:50:00Z\"");
	}

	@Test
	void anEventThatNoLongerExistsIsGoneWhenMovedAndFineWhenDeleted() {
		GoogleApiStub.script("PATCH", "/events/", 404, "{}");
		assertThatThrownBy(() -> calendar().moveEvent("rt-1", "evt-1", WHEN)).isInstanceOf(EventGone.class);
		GoogleApiStub.script("PATCH", "/events/", 410, "{}");
		assertThatThrownBy(() -> calendar().moveEvent("rt-1", "evt-1", WHEN)).isInstanceOf(EventGone.class);
		GoogleApiStub.script("DELETE", "/events/", 404, "{}");
		calendar().deleteEvent("rt-1", "evt-1");
		GoogleApiStub.script("DELETE", "/events/", 410, "{}");
		calendar().deleteEvent("rt-1", "evt-1");
	}

	@ParameterizedTest
	@CsvSource({ "429,,T", "500,,T", "503,,T", "403,rateLimitExceeded,T", "403,quota,T", "400,invalid_grant,A", "401,,A", "403,forbidden,A",
			"400,outro,T" })
	void classifiesTheGoogleFailures(int status, String text, char kind) {
		GoogleApiStub.script("POST", "/events", status, "{\"error\":\"" + (text == null ? "" : text) + "\"}");
		var thrown = assertThatThrownBy(() -> calendar().createMeetEvent("rt-1", WHEN, "a"));
		thrown.isInstanceOf(kind == 'T' ? Temporary.class : AuthRevoked.class);
	}

	@Test
	void aTokenRefreshRefusedWithInvalidGrantMeansTheAccessWasRevoked() {
		GoogleApiStub.script("POST", "/token", 400, "{\"error\":\"invalid_grant\"}");
		assertThatThrownBy(() -> calendar().createMeetEvent("rt-1", WHEN, "a")).isInstanceOf(AuthRevoked.class);
	}

	@Test
	void anUnauthorizedApiCallDropsTheCachedAccessToken() {
		var calendar = calendar();
		calendar.createMeetEvent("rt-1", WHEN, "a");
		GoogleApiStub.script("POST", "/events", 401, "{}");
		assertThatThrownBy(() -> calendar.createMeetEvent("rt-1", WHEN, "b")).isInstanceOf(AuthRevoked.class);
		calendar.createMeetEvent("rt-1", WHEN, "c");
		assertThat(GoogleApiStub.calls("POST", "/token")).hasSize(2);
	}

	@Test
	void aDroppedConnectionIsATemporaryFailure() {
		GoogleApiStub.scriptDrop("POST", "/events");
		assertThatThrownBy(() -> calendar().createMeetEvent("rt-1", WHEN, "a")).isInstanceOf(Temporary.class);
	}

	@Test
	void revokingNeverFailsEvenWhenGoogleIsDown() {
		calendar().revoke("rt-1");
		assertThat(form(GoogleApiStub.calls("POST", "/revoke").get(0).body())).containsEntry("token", "rt-1");
		GoogleApiStub.scriptDrop("POST", "/revoke");
		calendar().revoke("rt-1");
	}
}
