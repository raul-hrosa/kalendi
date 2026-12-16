package com.rhrosa.automation.health;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class JdbcDatabaseProbe implements DatabaseProbe {

	private final JdbcTemplate jdbc;

	JdbcDatabaseProbe(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void ping() {
		jdbc.queryForObject("SELECT 1", Integer.class);
	}
}
