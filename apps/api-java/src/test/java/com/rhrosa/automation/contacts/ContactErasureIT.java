package com.rhrosa.automation.contacts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.rhrosa.automation.auth.MembershipRole;
import com.rhrosa.automation.automation.InboundMessage;
import com.rhrosa.automation.automation.InboundMessages;
import com.rhrosa.automation.messaging.ChannelInput;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AutomationFixtures;
import com.rhrosa.automation.support.AutomationFixtures.Shop;
import com.rhrosa.automation.support.PostgresIT;

/** Apagar o paciente (LGPD): anonimiza o cadastro, apaga conversas e links, e mantém o financeiro. */
class ContactErasureIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	AutomationFixtures auto;
	@Autowired
	InboundMessages inbound;
	@Autowired
	JdbcTemplate jdbc;

	/** Um paciente que já conversou com o bot, tem sessões, uma série e um link de acesso. */
	private record Patient(Shop shop, UUID id, UUID conversation, UUID futureSession, UUID pastSession, UUID series) {
	}

	private Patient patient(String phone) throws Exception {
		Shop shop = auto.shop();
		return patient(shop, phone);
	}

	private Patient patient(Shop shop, String phone) throws Exception {
		var received = inbound.receive(new InboundMessage(shop.channelId(), phone, new ChannelInput.Text("oi"),
				UUID.randomUUID().toString()));
		received.processed().get();
		UUID tenant = shop.tenantId();
		UUID contact = jdbc.queryForObject("SELECT contact_id FROM conversations WHERE id = ?", UUID.class,
				received.conversationId());
		jdbc.update("UPDATE contacts SET name = 'Maria Souza', email = 'Maria@Exemplo.com', "
				+ "payment_rule = 'PAY_AT_SESSION' WHERE id = ?", contact);
		jdbc.update("INSERT INTO conversation_outcomes (id, tenant_id, conversation_id, module_key, type) "
				+ "VALUES (gen_random_uuid(), ?, ?, 'faq', 'faq.answered')", tenant, received.conversationId());
		UUID series = jdbc.queryForObject("INSERT INTO appointment_series (id, tenant_id, contact_id, service_id, "
				+ "weekday, start_time, starts_on, session_count) VALUES (gen_random_uuid(), ?, ?, ?, 1, '10:00', "
				+ "current_date, 4) RETURNING id", UUID.class, tenant, contact, shop.serviceId());
		// cada paciente da mesma empresa em um horário próprio (a agenda não aceita sobreposição)
		long slot = count("SELECT count(*) FROM appointments WHERE tenant_id = ?", tenant);
		UUID future = session(tenant, contact, shop.serviceId(),
				Instant.now().plus(3, ChronoUnit.DAYS).plus(slot, ChronoUnit.HOURS), "CONFIRMED", false);
		UUID past = session(tenant, contact, shop.serviceId(),
				Instant.now().minus(3, ChronoUnit.DAYS).minus(slot, ChronoUnit.HOURS), "COMPLETED", true);
		jdbc.update("INSERT INTO patient_access_tokens (id, tenant_id, email, token_hash, expires_at) "
				+ "VALUES (gen_random_uuid(), ?, 'maria@exemplo.com', ?, now() + interval '1 day')", tenant,
				"hash-" + UUID.randomUUID());
		return new Patient(shop, contact, received.conversationId(), future, past, series);
	}

	private UUID session(UUID tenant, UUID contact, UUID service, Instant start, String status, boolean paid) {
		var at = OffsetDateTime.ofInstant(start, ZoneOffset.UTC);
		return jdbc.queryForObject("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, "
				+ "scheduled_at, ends_at, status, paid, notes, cancel_reason, updated_at) VALUES (gen_random_uuid(), ?, "
				+ "?, ?, 'ADMIN', ?, ?, ?::\"AppointmentStatus\", ?, 'queixa de ansiedade', 'motivo pessoal', now()) "
				+ "RETURNING id", UUID.class, tenant, contact, service, at, at.plusMinutes(30), status, paid);
	}

	private ResultActions erase(Shop shop, UUID contact, String json) throws Exception {
		return erase(shop.session().bearer(), contact, json);
	}

	private ResultActions erase(String bearer, UUID contact, String json) throws Exception {
		return mvc.perform(post("/api/v1/contacts/" + contact + "/erase").header("Authorization", bearer)
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private long count(String sql, Object... args) {
		return jdbc.queryForObject(sql, Long.class, args);
	}

	private String text(String sql, Object... args) {
		return jdbc.queryForObject(sql, String.class, args);
	}

	@Test
	void anonymisesTheRegistrationAndDeletesConversationsKeepingTheFinancialRecord() throws Exception {
		Patient p = patient("+5511999990001");
		assertThat(count("SELECT count(*) FROM messages WHERE conversation_id = ?", p.conversation())).isPositive();

		erase(p.shop(), p.id(), "{\"confirm\":true}").andExpect(status().isOk())
				.andExpect(jsonPath("$.erased").value(true)).andExpect(jsonPath("$.cancelledSessions").value(1));

		assertThat(text("SELECT name || '|' || phone FROM contacts WHERE id = ?", p.id()))
				.isEqualTo("Paciente removido|removido:" + p.id());
		assertThat(text("SELECT coalesce(email, 'nulo') || '|' || coalesce(payment_rule::text, 'nulo') FROM contacts "
				+ "WHERE id = ?", p.id())).isEqualTo("nulo|nulo");
		assertThat(count("SELECT count(*) FROM contacts WHERE id = ? AND erased_at IS NOT NULL", p.id())).isEqualTo(1);

		for (String table : new String[] { "messages", "automation_executions", "automation_events",
				"conversation_outcomes" }) {
			assertThat(count("SELECT count(*) FROM " + table + " WHERE conversation_id = ?", p.conversation()))
					.as(table).isZero();
		}
		assertThat(count("SELECT count(*) FROM conversations WHERE contact_id = ?", p.id())).isZero();
		assertThat(count("SELECT count(*) FROM patient_access_tokens WHERE tenant_id = ?", p.shop().tenantId()))
				.isZero();
	}

	@Test
	void cancelsFutureSessionsEndsTheSeriesAndKeepsPastMoney() throws Exception {
		Patient p = patient("+5511999990001");

		erase(p.shop(), p.id(), "{\"confirm\":true}").andExpect(status().isOk());

		assertThat(text("SELECT status::text || '|' || cancel_reason FROM appointments WHERE id = ?", p.futureSession()))
				.isEqualTo("CANCELLED|Paciente removido");
		assertThat(count("SELECT count(*) FROM appointments WHERE id = ? AND cancelled_at IS NOT NULL",
				p.futureSession())).isEqualTo(1);
		// a sessão já feita continua, com o valor e o pagamento
		assertThat(text("SELECT status::text || '|' || paid FROM appointments WHERE id = ?", p.pastSession()))
				.isEqualTo("COMPLETED|true");
		// o texto livre some de todas
		assertThat(count("SELECT count(*) FROM appointments WHERE contact_id = ? AND (notes IS NOT NULL "
				+ "OR conversation_id IS NOT NULL) ", p.id())).isZero();
		assertThat(text("SELECT coalesce(cancel_reason, 'nulo') FROM appointments WHERE id = ?", p.pastSession()))
				.isEqualTo("nulo");
		assertThat(count("SELECT count(*) FROM appointment_series WHERE id = ? AND ended_at IS NOT NULL", p.series()))
				.isEqualTo(1);
	}

	@Test
	void doesNotTouchAnotherPatientOfTheSameCompany() throws Exception {
		Patient first = patient("+5511999990001");
		Patient second = patient(first.shop(), "+5511999990002");

		erase(first.shop(), first.id(), "{\"confirm\":true}").andExpect(status().isOk());

		assertThat(count("SELECT count(*) FROM conversations WHERE id = ?", second.conversation())).isEqualTo(1);
		assertThat(count("SELECT count(*) FROM messages WHERE conversation_id = ?", second.conversation()))
				.isPositive();
		assertThat(text("SELECT status::text FROM appointments WHERE id = ?", second.futureSession()))
				.isEqualTo("CONFIRMED");
		assertThat(text("SELECT name FROM contacts WHERE id = ?", second.id())).isEqualTo("Maria Souza");
	}

	@Test
	void auditsWithoutPersonalData() throws Exception {
		Patient p = patient("+5511999990001");

		erase(p.shop(), p.id(), "{\"confirm\":true}").andExpect(status().isOk());

		assertThat(fx.auditCount("contact.erased", p.shop().session().user().getId())).isEqualTo(1);
		String metadata = text("SELECT metadata::text FROM audit_logs WHERE action = 'contact.erased' "
				+ "AND tenant_id = ?", p.shop().tenantId());
		assertThat(metadata).contains("\"cancelledSessions\": 1").contains("\"conversations\": 1")
				.doesNotContain("Maria").doesNotContain("5511");
	}

	@Test
	void onlyAnAdministratorMayEraseAndNothingChangesOtherwise() throws Exception {
		Patient p = patient("+5511999990001");
		String agent = fx.sessionIn(p.shop().session().tenant(), MembershipRole.AGENT).bearer();

		erase(agent, p.id(), "{\"confirm\":true}").andExpect(status().isForbidden())
				.andExpect(jsonPath("$.error.message").value("Só quem administra a conta pode apagar um paciente"));

		assertThat(text("SELECT name FROM contacts WHERE id = ?", p.id())).isEqualTo("Maria Souza");
		assertThat(count("SELECT count(*) FROM conversations WHERE id = ?", p.conversation())).isEqualTo(1);
	}

	@Test
	void requiresTheExplicitConfirmation() throws Exception {
		Patient p = patient("+5511999990001");

		for (String body : new String[] { "{}", "{\"confirm\":false}", "{\"confirm\":\"true\"}" }) {
			erase(p.shop(), p.id(), body).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.error.details[0].path").value("confirm"));
		}
		assertThat(text("SELECT name FROM contacts WHERE id = ?", p.id())).isEqualTo("Maria Souza");
	}

	@Test
	void anotherCompanyOrAnAlreadyErasedPatientIs404() throws Exception {
		Patient p = patient("+5511999990001");

		erase(auto.shop(), p.id(), "{\"confirm\":true}").andExpect(status().isNotFound());
		erase(p.shop(), p.id(), "{\"confirm\":true}").andExpect(status().isOk());
		erase(p.shop(), p.id(), "{\"confirm\":true}").andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/contacts/" + p.id()).header("Authorization", p.shop().session().bearer()))
				.andExpect(status().isNotFound());
	}
}
