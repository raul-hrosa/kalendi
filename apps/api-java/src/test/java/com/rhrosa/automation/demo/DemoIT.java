package com.rhrosa.automation.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.tenant.TenantProvisioner;
import com.rhrosa.automation.tenant.TenantRepository;

class DemoIT extends PostgresIT {

	/** Está em demo.tenant-slugs (PostgresIT): a única empresa de teste cujo histórico o painel pode restaurar. */
	private static final String DEMO_SLUG = "demo-it";

	@Autowired
	DemoData demo;
	@Autowired
	TenantProvisioner provisioner;
	@Autowired
	TransactionTemplate tx;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	TenantRepository tenants;

	private UUID company() {
		String id = UUID.randomUUID().toString().substring(0, 8);
		return tx.execute(s -> provisioner.provision("Demo " + id, "demo-" + id));
	}

	private int count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Integer.class, args);
	}

	private int rows(String table, UUID tenant) {
		return count("SELECT count(*) FROM " + table + " WHERE tenant_id = ?", tenant);
	}

	@Test
	void theSameMomentGivesTheSameHistory() {
		UUID tenant = company();
		Instant now = Instant.parse("2026-12-16T15:00:00Z");
		DemoResult first = demo.reset(tenant, now);
		DemoResult second = demo.reset(tenant, now);
		assertThat(second).isEqualTo(first);
	}

	@Test
	void resettingWipesWhatWasThereAndNeverTouchesAnotherCompany() {
		UUID mine = company();
		UUID other = company();
		demo.reset(other);
		int otherContacts = rows("contacts", other);
		int otherAppointments = rows("appointments", other);
		jdbc.update("INSERT INTO contacts (id, tenant_id, name, phone, updated_at) VALUES (gen_random_uuid(), ?, "
				+ "'Cliente real', '+5511900000000', now())", mine);

		demo.reset(mine);

		assertThat(count("SELECT count(*) FROM contacts WHERE tenant_id = ? AND name = 'Cliente real'", mine)).isZero();
		assertThat(rows("contacts", other)).isEqualTo(otherContacts);
		assertThat(rows("appointments", other)).isEqualTo(otherAppointments);
	}

	// ---- psicólogo ----

	@Test
	void aPsychologistGetsPatientsSeriesAndPendingRequests() {
		UUID tenant = company();
		DemoResult result = demo.reset(tenant);

		assertThat(result.contacts()).isEqualTo(8);
		assertThat(result.series()).isEqualTo(5);
		// 1 avulso + 5 séries de 9 sessões + 2 pedidos pendentes
		assertThat(result.appointments()).isEqualTo(48);
		assertThat(rows("appointments", tenant)).isEqualTo(48);
		assertThat(rows("appointment_series", tenant)).isEqualTo(5);
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND status = 'PENDING' "
				+ "AND source = 'PUBLIC_LINK'", tenant)).isEqualTo(2);
		// dois pagamentos a receber, uma falta e uma sessão cancelada por feriado
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND status = 'COMPLETED' AND NOT paid",
				tenant)).isEqualTo(2);
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND status = 'NO_SHOW'", tenant))
				.isEqualTo(1);
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND status = 'CANCELLED' "
				+ "AND cancel_reason = 'Feriado'", tenant)).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM tenant_settings WHERE tenant_id = ? AND public_booking_enabled", tenant))
				.isEqualTo(1);
		// sessões online têm link do Meet, presenciais não
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND modality = 'ONLINE' "
				+ "AND meet_url IS NULL AND series_id IS NOT NULL", tenant)).isZero();
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND modality = 'IN_PERSON' "
				+ "AND meet_url IS NOT NULL", tenant)).isZero();
		// o que é futuro nunca está como realizado
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND ends_at > now() "
				+ "AND status IN ('COMPLETED','NO_SHOW')", tenant)).isZero();
	}

	// ---- painel da empresa ----

	private UUID demoTenant() {
		return jdbc.query("SELECT id FROM tenants WHERE slug = ?", (rs, i) -> rs.getObject("id", UUID.class), DEMO_SLUG)
				.stream().findFirst()
				.orElseGet(() -> tx.execute(s -> provisioner.provision("Demo IT", DEMO_SLUG)));
	}

	@Test
	void anAdminOfADemoCompanyRestoresItAndTheActionIsAudited() throws Exception {
		UUID tenant = demoTenant();
		AuthFixtures.Session admin = fx.sessionIn(tenants.findById(tenant).orElseThrow(), MembershipRole.ADMIN);
		mvc.perform(post("/api/v1/demo/reset").header("Authorization", admin.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.contacts").value(8)).andExpect(jsonPath("$.appointments").value(48))
				.andExpect(jsonPath("$.series").value(5));
		assertThat(fx.auditCount("demo.reset", admin.user().getId())).isEqualTo(1);
	}

	@Test
	void aRealCompanyCannotBeRestoredFromThePanel() throws Exception {
		AuthFixtures.Session admin = fx.session();
		jdbc.update("INSERT INTO contacts (id, tenant_id, name, phone, updated_at) VALUES (gen_random_uuid(), ?, "
				+ "'Cliente real', '+5511911111111', now())", admin.tenant().getId());
		mvc.perform(post("/api/v1/demo/reset").header("Authorization", admin.bearer()))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.error.message").value("Recurso não encontrado"));
		assertThat(count("SELECT count(*) FROM contacts WHERE tenant_id = ? AND name = 'Cliente real'",
				admin.tenant().getId())).isEqualTo(1);
	}

	@Test
	void onlyAnAdminRestoresADemoCompany() throws Exception {
		UUID tenant = demoTenant();
		AuthFixtures.Session agent = fx.sessionIn(tenants.findById(tenant).orElseThrow(), MembershipRole.AGENT);
		mvc.perform(post("/api/v1/demo/reset").header("Authorization", agent.bearer())).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.message").value("Apenas administradores"));
	}

	@Test
	void restoringNeedsALogin() throws Exception {
		mvc.perform(post("/api/v1/demo/reset")).andExpect(status().isUnauthorized());
	}
}
