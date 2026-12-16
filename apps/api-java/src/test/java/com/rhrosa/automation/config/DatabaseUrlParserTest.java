package com.rhrosa.automation.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DatabaseUrlParserTest {

	@Test
	void parsesBasicUrl() {
		var parsed = DatabaseUrlParser.parse("postgresql://rhrosa:rhrosa_dev@localhost:54329/rhrosa");

		assertThat(parsed.jdbcUrl()).isEqualTo("jdbc:postgresql://localhost:54329/rhrosa");
		assertThat(parsed.username()).isEqualTo("rhrosa");
		assertThat(parsed.password()).isEqualTo("rhrosa_dev");
	}

	@Test
	void decodesPercentEncodedPassword() {
		var parsed = DatabaseUrlParser.parse("postgres://u:p%40ss%2Fw%3Ard@h:5432/d");

		assertThat(parsed.password()).isEqualTo("p@ss/w:rd");
		assertThat(parsed.jdbcUrl()).isEqualTo("jdbc:postgresql://h:5432/d");
	}

	@Test
	void keepsLiteralPlusInPassword() {
		assertThat(DatabaseUrlParser.parse("postgresql://u:a+b@h/d").password()).isEqualTo("a+b");
	}

	@Test
	void acceptsPostgresSchemeAndDefaultPort() {
		assertThat(DatabaseUrlParser.parse("postgres://u:p@db.example.com/app").jdbcUrl())
				.isEqualTo("jdbc:postgresql://db.example.com:5432/app");
	}

	@Test
	void keepsQueryParams() {
		assertThat(DatabaseUrlParser.parse("postgresql://u:p@h:5432/d?sslmode=require").jdbcUrl())
				.isEqualTo("jdbc:postgresql://h:5432/d?sslmode=require");
	}

	@Test
	void rejectsOtherSchemes() {
		assertThatThrownBy(() -> DatabaseUrlParser.parse("mysql://u:p@h/d"))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
