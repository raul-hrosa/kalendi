package com.rhrosa.automation.auth;

import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.rhrosa.automation.config.AppProperties;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** Cookie httpOnly do painel: SameSite=Lax e Secure em produção. */
@Component
public class SessionCookie {

	public static final String NAME = "rhrosa_session";
	private static final String BEARER = "Bearer ";

	private final boolean secure;

	SessionCookie(AppProperties props) {
		this.secure = props.production();
	}

	/** Token da requisição: {@code Authorization: Bearer} (testes, ferramentas) ou o cookie do painel. */
	public static String read(HttpServletRequest request) {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header != null && header.startsWith(BEARER)) {
			String token = header.substring(BEARER.length()).trim();
			return token.isEmpty() ? null : token;
		}
		Cookie[] cookies = request.getCookies();
		if (cookies != null) {
			for (Cookie cookie : cookies) {
				if (NAME.equals(cookie.getName())) {
					return cookie.getValue();
				}
			}
		}
		return null;
	}

	public void write(HttpServletResponse response, String token, Duration maxAge) {
		response.addHeader(HttpHeaders.SET_COOKIE, cookie(token, maxAge).toString());
	}

	public void clear(HttpServletResponse response) {
		response.addHeader(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO).toString());
	}

	private ResponseCookie cookie(String value, Duration maxAge) {
		return ResponseCookie.from(NAME, value).httpOnly(true).secure(secure).sameSite("Lax").path("/")
				.maxAge(maxAge).build();
	}
}
