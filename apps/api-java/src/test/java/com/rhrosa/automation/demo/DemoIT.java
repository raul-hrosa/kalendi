package com.rhrosa.automation.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.auth.User;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.tenant.Tenant;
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
	TokenService tokens;
	@Autowired
	TenantRepository tenants;

	private UUID company(Tenant.BusinessType type) {
		String id = UUID.randomUUID().toString().substring(0, 8);
		return tx.execute(s -> provisioner.provision("Demo " + id, "demo-" + id, type));
	}

	private int count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Integer.class, args);
	}

	private int rows(String table, UUID tenant) {
		return count("SELECT count(*) FROM " + table + " WHERE tenant_id = ?", tenant);
	}

	// ---- clínica ----

	@Test
	void aClinicGetsConversationsMessagesAndAppointmentsFromTheRealEngine() {
		UUID tenant = company(Tenant.BusinessType.CLINIC);
		DemoResult result = demo.reset(tenant);

		assertThat(result.conversations()).isEqualTo(25);
		assertThat(result.contacts()).isEqualTo(15);
		assertThat(result.messages()).isGreaterThan(100);
		assertThat(result.appointments()).isGreaterThan(5);
		assertThat(rows("conversations", tenant)).isEqualTo(25);
		assertThat(rows("messages", tenant)).isEqualTo(result.messages());
		assertThat(rows("appointments", tenant)).isEqualTo(result.appointments());
		// o bot agendou de verdade (resultado do funil) e a recepção também
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND source = 'BOT'", tenant)).isPositive();
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND source = 'ADMIN'", tenant)).isEqualTo(6);
		assertThat(count("SELECT count(*) FROM conversation_outcomes WHERE tenant_id = ? AND type = 'appointment.created'",
				tenant)).isPositive();
		assertThat(count("SELECT count(*) FROM automation_events WHERE tenant_id = ?", tenant)).isPositive();
		// toda conversa tem mensagens, e as recentes ficam abertas (uma em modo humano, aguardando)
		assertThat(count("SELECT count(*) FROM conversations c WHERE c.tenant_id = ? AND NOT EXISTS "
				+ "(SELECT 1 FROM messages m WHERE m.conversation_id = c.id)", tenant)).isZero();
		assertThat(count("SELECT count(*) FROM conversations WHERE tenant_id = ? AND status = 'OPEN'", tenant)).isPositive();
		assertThat(count("SELECT count(*) FROM conversations WHERE tenant_id = ? AND mode = 'HUMAN'", tenant)).isPositive();
		// nenhuma sessão futura de ontem: o que é futuro não está marcado como realizado
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND scheduled_at > now() "
				+ "AND status IN ('COMPLETED','NO_SHOW')", tenant)).isZero();
	}

	@Test
	void aSmallBusinessGetsALighterHistory() {
		UUID tenant = company(Tenant.BusinessType.SALON);
		DemoResult result = demo.reset(tenant);
		assertThat(result.conversations()).isEqualTo(10);
		assertThat(result.contacts()).isEqualTo(6);
		assertThat(result.appointments()).isPositive();
		assertThat(count("SELECT count(*) FROM appointments WHERE tenant_id = ? AND source = 'ADMIN'", tenant)).isEqualTo(3);
	}

	@Test
	void theSameMomentAndSeedGiveTheSameHistory() {
		UUID tenant = company(Tenant.BusinessType.CLINIC);
		Instant now = Instant.parse("2026-12-16T15:00:00Z");
		DemoResult first = demo.reset(tenant, now, DemoData.SEED);
		DemoResult second = demo.reset(tenant, now, DemoData.SEED);
		assertThat(second).isEqualTo(first);
		DemoResult other = demo.reset(tenant, now, DemoData.SEED + 1);
		assertThat(other.conversations()).isEqualTo(first.conversations());
	}

	@Test
	void resettingWipesWhatWasThereAndNeverTouchesAnotherCompany() {
		UUID mine = company(Tenant.BusinessType.CLINIC);
		UUID other = company(Tenant.BusinessType.CLINIC);
		demo.reset(other);
		int otherContacts = rows("contacts", other);
		int otherMessages = rows("messages", other);
		jdbc.update("INSERT INTO contacts (id, tenant_id, name, phone, updated_at) VALUES (gen_random_uuid(), ?, "
				+ "'Cliente real', '+5511900000000', now())", mine);

		demo.reset(mine);

		assertThat(count("SELECT count(*) FROM contacts WHERE tenant_id = ? AND name = 'Cliente real'", mine)).isZero();
		assertThat(rows("contacts", other)).isEqualTo(otherContacts);
		assertThat(rows("messages", other)).isEqualTo(otherMessages);
	}

	@Test
	void aFailureRollsEverythingBack() {
		UUID tenant = company(Tenant.BusinessType.CLINIC);
		demo.reset(tenant);
		int before = rows("messages", tenant);
		// sem canal simulador o gerador falha depois de apagar o histórico: tudo volta atrás
		jdbc.update("UPDATE channel_accounts SET channel_type = 'WHATSAPP_CLOUD' WHERE tenant_id = ?", tenant);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> demo.reset(tenant)).isInstanceOf(RuntimeException.class);
		assertThat(rows("messages", tenant)).isEqualTo(before);
	}

	// ---- psicólogo ----

	@Test
	void aPsychologistGetsPatientsSeriesAndPendingRequests() {
		UUID tenant = company(Tenant.BusinessType.PSYCHOLOGIST);
		DemoResult result = demo.reset(tenant);

		assertThat(result.conversations()).isZero();
		assertThat(result.messages()).isZero();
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
				.orElseGet(() -> tx.execute(s -> provisioner.provision("Demo IT", DEMO_SLUG, Tenant.BusinessType.CLINIC)));
	}

	@Test
	void anAdminOfADemoCompanyRestoresItAndTheActionIsAudited() throws Exception {
		UUID tenant = demoTenant();
		AuthFixtures.Session admin = fx.sessionIn(tenants.findById(tenant).orElseThrow(), MembershipRole.ADMIN);
		mvc.perform(post("/api/v1/demo/reset").header("Authorization", admin.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.conversations").value(25)).andExpect(jsonPath("$.contacts").value(15));
		assertThat(fx.auditCount("demo.reset", admin.user().getId())).isEqualTo(1);
	}

	@Test
	void aRealCompanyCannotBeRestoredFromThePanel() throws Exception {
		AuthFixtures.Session admin = fx.sessionWithSettings();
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

	// ---- console da plataforma ----

	@Test
	void theConsoleRestoresAnyCompanyAndAuditsOnlyCounts() throws Exception {
		UUID tenant = company(Tenant.BusinessType.PSYCHOLOGIST);
		User operator = fx.user();
		fx.makePlatformAdmin(operator);
		String bearer = "Bearer " + tokens.sign(operator.getId(), null).token();

		mvc.perform(post("/api/v1/platform/tenants/" + tenant + "/demo-reset").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON)).andExpect(status().isOk()).andExpect(jsonPath("$.ok").value(true))
				.andExpect(jsonPath("$.counts.appointments").value(48)).andExpect(jsonPath("$.counts.series").value(5));

		List<Map<String, Object>> rows = jdbc.queryForList(
				"SELECT metadata::text AS metadata FROM audit_logs WHERE action = 'demo.reset' AND tenant_id = ?", tenant);
		assertThat(rows).hasSize(1);
		assertThat((String) rows.get(0).get("metadata")).contains("\"appointments\"").doesNotContain("Marina");
	}

	@Test
	void theConsoleAnswers404ForAnUnknownCompany() throws Exception {
		User operator = fx.user();
		fx.makePlatformAdmin(operator);
		String bearer = "Bearer " + tokens.sign(operator.getId(), null).token();
		mvc.perform(post("/api/v1/platform/tenants/" + UUID.randomUUID() + "/demo-reset").header("Authorization", bearer))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.error.message").value("Empresa não encontrado"));
	}
}
