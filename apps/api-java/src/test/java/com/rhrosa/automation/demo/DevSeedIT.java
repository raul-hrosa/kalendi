package com.rhrosa.automation.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.support.PostgresIT;

class DevSeedIT extends PostgresIT {

	@Autowired
	DevSeed seed;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	PasswordEncoder encoder;

	private int count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Integer.class, args);
	}

	private UUID tenant(String slug) {
		return jdbc.queryForObject("SELECT id FROM tenants WHERE slug = ?", UUID.class, slug);
	}

	@Test
	void seedsTheTeamAndThreeCompaniesOnceAndKeepsThemOnTheSecondRun() {
		var created = seed.seed("senha-demo-123", "senha-equipe-123");
		assertThat(created).containsExactly("clinica-saude", "studio-bella", "helena-souza");

		// equipe RHROSA: administradora da plataforma e membro ADMIN de cada empresa
		assertThat(jdbc.queryForObject("SELECT platform_role::text FROM users WHERE email = 'operador@demo.local'",
				String.class)).isEqualTo("ADMIN");
		assertThat(count("SELECT count(*) FROM tenant_memberships m JOIN users u ON u.id = m.user_id "
				+ "WHERE u.email = 'operador@demo.local' AND m.role = 'ADMIN'")).isGreaterThanOrEqualTo(3);
		// o admin de cada empresa entra com a senha do seed
		String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = 'admin@demo.local'", String.class);
		assertThat(encoder.matches("senha-demo-123", hash)).isTrue();

		// histórico: conversas na clínica, sessões na psicóloga
		assertThat(count("SELECT count(*) FROM conversations WHERE tenant_id = ?", tenant("clinica-saude"))).isEqualTo(25);
		assertThat(count("SELECT count(*) FROM conversations WHERE tenant_id = ?", tenant("studio-bella"))).isEqualTo(10);
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ?", tenant("helena-souza"))).isEqualTo(48);

		// a psicóloga da demonstração abre com assinatura ativa e e-mail verificado
		assertThat(jdbc.queryForObject("SELECT status::text FROM subscriptions WHERE tenant_id = ?", String.class,
				tenant("helena-souza"))).isEqualTo("ACTIVE");
		assertThat(count("SELECT count(*) FROM users WHERE email = 'helena@demo.local' AND email_verified_at IS NOT NULL"))
				.isEqualTo(1);

		int contacts = count("SELECT count(*) FROM contacts WHERE tenant_id = ?", tenant("clinica-saude"));
		assertThat(seed.seed("senha-demo-123", "senha-equipe-123")).isEmpty();
		assertThat(count("SELECT count(*) FROM tenants WHERE slug IN ('clinica-saude','studio-bella','helena-souza')"))
				.isEqualTo(3);
		assertThat(count("SELECT count(*) FROM contacts WHERE tenant_id = ?", tenant("clinica-saude"))).isEqualTo(contacts);
	}

	@Test
	void createsAPlatformAdminAndPromotesAnExistingUserAuditingBoth() {
		String email = "Nova.Equipe." + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com";
		assertThat(seed.createPlatformAdmin(email, "Nova Equipe", "uma-senha-bem-longa")).isTrue();
		String lower = email.toLowerCase();
		assertThat(jdbc.queryForObject("SELECT platform_role::text FROM users WHERE email = ?", String.class, lower))
				.isEqualTo("ADMIN");
		assertThat(count("SELECT count(*) FROM audit_logs WHERE action = 'platform.admin_created' "
				+ "AND metadata->>'via' = 'cli' AND actor_user_id = (SELECT id FROM users WHERE email = ?)", lower))
				.isEqualTo(1);

		// de novo: promove, troca nome e senha, e audita como promoção
		assertThat(seed.createPlatformAdmin(lower, "Outro Nome", "outra-senha-bem-longa")).isFalse();
		String hash = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, lower);
		assertThat(encoder.matches("outra-senha-bem-longa", hash)).isTrue();
		assertThat(jdbc.queryForObject("SELECT name FROM users WHERE email = ?", String.class, lower)).isEqualTo("Outro Nome");
		assertThat(count("SELECT count(*) FROM audit_logs WHERE action = 'platform.admin_promoted' "
				+ "AND actor_user_id = (SELECT id FROM users WHERE email = ?)", lower)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM users WHERE email = ?", lower)).isEqualTo(1);
	}

	@Test
	void refusesAWeakPasswordABadEmailAndAMissingName() {
		assertThatThrownBy(() -> seed.createPlatformAdmin("x@exemplo.com", "X", "curta"))
				.isInstanceOfSatisfying(AppException.class, e -> assertThat(e.details().toString()).contains("password"));
		assertThatThrownBy(() -> seed.createPlatformAdmin("sem-arroba", "X", "uma-senha-bem-longa"))
				.isInstanceOf(AppException.class);
		assertThatThrownBy(() -> seed.createPlatformAdmin("y@exemplo.com", " ", "uma-senha-bem-longa"))
				.isInstanceOf(AppException.class);
		assertThat(count("SELECT count(*) FROM users WHERE email IN ('x@exemplo.com','y@exemplo.com')")).isZero();
	}

	// ---- o que o ambiente pede (sem subir o Spring) ----

	private static AppProperties app(String nodeEnv) {
		return new AppProperties(nodeEnv, URI.create("http://localhost:3000"), 0, "a".repeat(32), "b".repeat(32), null,
				"postgresql://x");
	}

	@Test
	void theSeedNeverRunsInProduction() {
		var props = new SeedProperties(true, "senha-demo-123", "senha-equipe-123", null, null, null);
		var runner = new SeedRunner(props, app("production"), seed);
		assertThatThrownBy(() -> runner.run(null)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("produção");
	}

	@Test
	void theSeedNeedsBothPasswords() {
		var props = new SeedProperties(true, "senha-demo-123", "  ", null, null, null);
		var runner = new SeedRunner(props, app("development"), seed);
		assertThatThrownBy(() -> runner.run(null)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining("SEED_PLATFORM_PASSWORD");
	}

	@Test
	void withoutAnyRequestTheRunnerDoesNothing() {
		int users = count("SELECT count(*) FROM users");
		new SeedRunner(new SeedProperties(false, null, null, null, null, null), app("development"), seed).run(null);
		assertThat(count("SELECT count(*) FROM users")).isEqualTo(users);
	}
}
