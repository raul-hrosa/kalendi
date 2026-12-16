package com.rhrosa.automation.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.rhrosa.automation.config.AppProperties;

class SessionCookieTest {

	private static SessionCookie cookie(String nodeEnv) {
		return new SessionCookie(new AppProperties(nodeEnv, URI.create("http://localhost:3000"), 0, "j".repeat(32),
				"s".repeat(32), null, "db"));
	}

	@Test
	void productionCookiesAreSecureHttpOnlyAndLax() {
		var response = new MockHttpServletResponse();
		cookie("production").write(response, "abc", Duration.ofHours(12));
		assertThat(response.getHeader("Set-Cookie")).contains("rhrosa_session=abc", "Secure", "HttpOnly",
				"SameSite=Lax", "Path=/", "Max-Age=43200");
	}

	@Test
	void developmentCookiesAreNotSecure() {
		var response = new MockHttpServletResponse();
		cookie("development").write(response, "abc", Duration.ofHours(12));
		assertThat(response.getHeader("Set-Cookie")).doesNotContain("Secure");
	}

	@Test
	void bearerWinsOverTheCookieAndBlankBearerIsIgnored() {
		var request = new MockHttpServletRequest();
		request.addHeader("Authorization", "Bearer do-header");
		request.setCookies(new jakarta.servlet.http.Cookie("rhrosa_session", "do-cookie"));
		assertThat(SessionCookie.read(request)).isEqualTo("do-header");

		var blank = new MockHttpServletRequest();
		blank.addHeader("Authorization", "Bearer   ");
		assertThat(SessionCookie.read(blank)).isNull();
		assertThat(SessionCookie.read(new MockHttpServletRequest())).isNull();
	}
}
