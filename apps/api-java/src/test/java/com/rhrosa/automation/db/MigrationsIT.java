package com.rhrosa.automation.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import com.rhrosa.automation.contacts.ContactRepository;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.tenant.TenantRepository;

class MigrationsIT extends PostgresIT {

	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	TenantRepository tenants;
	@Autowired
	ContactRepository contacts;

	/** As 15 migrations do Prisma, mais a V16 (rate limit compartilhado) e a V17 (valor da sessão) a V18 (cortesia) a V19 (catálogo de planos) e a V20 (itens e histórico da assinatura), que só existem no Java. */
	@Test
	void appliesAllMigrations() {
		Integer applied = jdbc.queryForObject("select count(*) from flyway_schema_history where success", Integer.class);
		assertThat(applied).isEqualTo(21);
	}

	@Test
	void createsExpectedTables() {
		List<String> tables = jdbc.queryForList(
				"select table_name from information_schema.tables where table_schema = 'public' "
						+ "and table_name <> 'flyway_schema_history'",
				String.class);
		assertThat(tables).contains("tenants", "contacts", "appointments", "messages", "audit_logs", "faq_entries", "rate_limits");
		assertThat(tables).hasSize(34);
	}

	@Test
	void keepsBtreeGistExtension() {
		Integer found = jdbc.queryForObject("select count(*) from pg_extension where extname = 'btree_gist'",
				Integer.class);
		assertThat(found).isEqualTo(1);
	}

	@Test
	void hibernateMappingsMatchTheSchema() {
		// ddl-auto=validate já barra a subida se alguma coluna divergir; aqui as consultas de fato executam.
		assertThatCode(() -> {
			tenants.count();
			contacts.count();
		}).doesNotThrowAnyException();
	}
}
