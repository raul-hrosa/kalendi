package com.rhrosa.automation.config;

import static org.assertj.core.api.Assertions.assertThat;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.rhrosa.automation.support.PostgresIT;
import com.zaxxer.hikari.HikariDataSource;

class HikariPoolIT extends PostgresIT {

	@Autowired
	DataSource dataSource;

	@Test
	void poolUsesConfiguredLimits() throws Exception {
		HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);

		assertThat(pool.getConnectionTimeout()).as("falha rápida com banco fora do ar").isEqualTo(5_000);
		assertThat(pool.getMaximumPoolSize()).isEqualTo(10);
		assertThat(pool.getMaxLifetime()).isEqualTo(1_800_000);
	}
}
