package com.rhrosa.automation.config;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/** Converte a URL no formato do .env (postgresql://usuario:senha@host:porta/banco) em dados JDBC. */
public final class DatabaseUrlParser {

	public record Parsed(String jdbcUrl, String username, String password) {
	}

	private DatabaseUrlParser() {
	}

	public static Parsed parse(String url) {
		URI uri = URI.create(url);
		String scheme = uri.getScheme();
		if (!"postgresql".equals(scheme) && !"postgres".equals(scheme)) {
			throw new IllegalArgumentException("DATABASE_URL precisa usar o esquema postgresql://");
		}
		String userInfo = uri.getRawUserInfo();
		String user = "";
		String password = "";
		if (userInfo != null) {
			int colon = userInfo.indexOf(':');
			user = decode(colon < 0 ? userInfo : userInfo.substring(0, colon));
			password = colon < 0 ? "" : decode(userInfo.substring(colon + 1));
		}
		int port = uri.getPort() < 0 ? 5432 : uri.getPort();
		String query = uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery();
		String jdbc = "jdbc:postgresql://" + uri.getHost() + ":" + port + uri.getRawPath() + query;
		return new Parsed(jdbc, user, password);
	}

	/** Decodifica %XX sem tratar "+" como espaço (senhas podem ter "+" literal). */
	private static String decode(String raw) {
		return URLDecoder.decode(raw.replace("+", "%2B"), StandardCharsets.UTF_8);
	}
}
