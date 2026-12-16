package com.rhrosa.automation.archfixtures;

import org.springframework.jdbc.core.JdbcTemplate;

/** Fixture: SQL direto ignora o @TenantId. Não é bean. */
public class BadJdbcUser {

	private final JdbcTemplate jdbc;

	public BadJdbcUser(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	public Object run() {
		return jdbc.queryForList("select * from contacts");
	}
}
