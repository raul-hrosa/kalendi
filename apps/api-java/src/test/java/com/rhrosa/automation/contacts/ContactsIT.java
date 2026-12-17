package com.rhrosa.automation.contacts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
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

import com.jayway.jsonpath.JsonPath;
import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

class ContactsIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;
	@Autowired
	JdbcTemplate jdbc;

	private ResultActions create(Session s, String json) throws Exception {
		return mvc.perform(post("/api/v1/contacts").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions update(Session s, String id, String json) throws Exception {
		return mvc.perform(patch("/api/v1/contacts/" + id).header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions list(Session s, String query) throws Exception {
		return mvc.perform(get("/api/v1/contacts" + query).header("Authorization", s.bearer()));
	}

	/** Busca com o texto exatamente como a pessoa digitou (sem passar por codificação de URL feita à mão). */
	private ResultActions search(Session s, String text) throws Exception {
		return mvc.perform(get("/api/v1/contacts").param("search", text).header("Authorization", s.bearer()));
	}

	private String created(Session s, String name, String phone) throws Exception {
		String body = create(s, "{\"name\":\"" + name + "\",\"phone\":\"" + phone + "\"}").andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.id");
	}

	private UUID service(Session s, String price) {
		return jdbc.queryForObject("INSERT INTO services (id, tenant_id, name, duration_minutes, price, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, 'Consulta', 50, ?, now()) RETURNING id", UUID.class,
				s.tenant().getId(), price == null ? null : new BigDecimal(price));
	}

	private void appointment(Session s, String contactId, UUID service, Instant start, String status, boolean paid) {
		var at = OffsetDateTime.ofInstant(start, ZoneOffset.UTC);
		jdbc.update("INSERT INTO appointments (id, tenant_id, contact_id, service_id, source, scheduled_at, ends_at, "
				+ "status, paid, updated_at) VALUES (gen_random_uuid(), ?, ?, ?, 'ADMIN', ?, ?, ?::\"AppointmentStatus\", "
				+ "?, now())", s.tenant().getId(), UUID.fromString(contactId), service, at, at.plusMinutes(50), status,
				paid);
	}

	private void conversation(Session s, String contactId) {
		UUID channel = jdbc.queryForObject("INSERT INTO channel_accounts (id, tenant_id, channel_type, external_id, "
				+ "updated_at) VALUES (gen_random_uuid(), ?, 'SIMULATOR', ?, now()) RETURNING id", UUID.class,
				s.tenant().getId(), "sim-" + UUID.randomUUID());
		jdbc.update("INSERT INTO conversations (id, tenant_id, contact_id, channel_account_id, updated_at) "
				+ "VALUES (gen_random_uuid(), ?, ?, ?, now())", s.tenant().getId(), UUID.fromString(contactId),
				channel);
	}

	// ───────────── cadastro ─────────────

	@Test
	void needsALogin() throws Exception {
		mvc.perform(get("/api/v1/contacts")).andExpect(status().isUnauthorized());
	}

	@Test
	void createsAPatientNormalisingTheFields() throws Exception {
		Session s = fx.session();
		create(s, "{\"name\":\"  maria   da  silva \",\"phone\":\" +5511999990001 \",\"email\":\"  Maria@Exemplo.COM \","
				+ "\"paymentRule\":\"PAY_AT_SESSION\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("maria da silva"))
				.andExpect(jsonPath("$.phone").value("+5511999990001"))
				.andExpect(jsonPath("$.email").value("maria@exemplo.com"))
				.andExpect(jsonPath("$.paymentRule").value("PAY_AT_SESSION"))
				.andExpect(jsonPath("$.createdAt").isNotEmpty()).andExpect(jsonPath("$.updatedAt").isNotEmpty());
	}

	@Test
	void emailAndRuleAreOptional() throws Exception {
		Session s = fx.session();
		create(s, "{\"name\":\"João\",\"phone\":\"+5511999990002\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value(nullValue())).andExpect(jsonPath("$.paymentRule").value(nullValue()));
	}

	@Test
	void aDuplicatePhoneIsA409OnlyInsideTheSameCompany() throws Exception {
		Session s = fx.session();
		created(s, "Maria Silva", "+5511999990003");
		create(s, "{\"name\":\"Outra Pessoa\",\"phone\":\"+5511999990003\"}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.error.code").value("CONFLICT"))
				.andExpect(jsonPath("$.error.message").value("Já existe um paciente com este telefone"))
				.andExpect(jsonPath("$.error.details[0].path").value("phone"));
		created(fx.session(), "Maria Silva", "+5511999990003");
	}

	@Test
	void validatesTheCreateBody() throws Exception {
		Session s = fx.session();
		create(s, "{\"name\":\"asd123\",\"phone\":\"11999990001\",\"email\":\"sem-arroba\",\"paymentRule\":\"NUNCA\"}")
				.andExpect(status().isBadRequest());
		create(s, "{\"name\":\"asd123\",\"phone\":\"11999990001\",\"email\":\"sem-arroba\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[?(@.path=='name')]").isNotEmpty())
				.andExpect(jsonPath("$.error.details[?(@.path=='phone')]").isNotEmpty())
				.andExpect(jsonPath("$.error.details[?(@.path=='email')]").isNotEmpty());
		create(s, "{}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[?(@.path=='name')]").isNotEmpty())
				.andExpect(jsonPath("$.error.details[?(@.path=='phone')]").isNotEmpty());
		create(s, "{\"name\":\"A\",\"phone\":\"+5511999990009\"}").andExpect(status().isBadRequest());
		create(s, "{\"name\":\"" + "a".repeat(81) + "\",\"phone\":\"+5511999990009\"}")
				.andExpect(status().isBadRequest());
		create(s, "{\"name\":\"José d'Ávila-Souza Jr.\",\"phone\":\"+5511999990009\"}").andExpect(status().isOk());
	}

	// ───────────── lista ─────────────

	@Test
	void listsNewestFirstAndPagesByCursor() throws Exception {
		Session s = fx.session();
		String a = created(s, "Ana", "+5511900000001");
		String b = created(s, "Bia", "+5511900000002");
		String c = created(s, "Caio", "+5511900000003");
		String d = created(s, "Duda", "+5511900000004");
		String e = created(s, "Edu", "+5511900000005");
		String first = list(s, "?limit=2").andExpect(status().isOk()).andExpect(jsonPath("$.items.length()").value(2))
				.andExpect(jsonPath("$.items[0].id").value(e)).andExpect(jsonPath("$.items[1].id").value(d))
				.andExpect(jsonPath("$.nextCursor").value(d)).andReturn().getResponse().getContentAsString();
		assertThat(first).contains("conversationCount");
		list(s, "?limit=2&cursor=" + d).andExpect(jsonPath("$.items[0].id").value(c))
				.andExpect(jsonPath("$.items[1].id").value(b)).andExpect(jsonPath("$.nextCursor").value(b));
		list(s, "?limit=2&cursor=" + b).andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].id").value(a)).andExpect(jsonPath("$.nextCursor").value(nullValue()));
		// cursor desconhecido é ignorado, como no NestJS
		list(s, "?limit=1&cursor=" + UUID.randomUUID()).andExpect(jsonPath("$.items[0].id").value(e));
	}

	@Test
	void searchesNamePhoneAndEmailIgnoringCase() throws Exception {
		Session s = fx.session();
		created(s, "Maria Souza", "+5511911110001");
		String joao = created(s, "João Lima", "+5511922220002");
		update(s, joao, "{\"email\":\"joao.lima@exemplo.com\"}").andExpect(status().isOk());
		search(s, "MARIA").andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].name").value("Maria Souza"));
		search(s, "22220002").andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].id").value(joao));
		search(s, "+55 (11) 92222").andExpect(jsonPath("$.items.length()").value(1))
				.andExpect(jsonPath("$.items[0].id").value(joao));
		search(s, "EXEMPLO.com").andExpect(jsonPath("$.items.length()").value(1));
		search(s, "ninguem").andExpect(jsonPath("$.items.length()").value(0));
	}

	@Test
	void aSearchIsLiteralAndNeverAWildcard() throws Exception {
		Session s = fx.session();
		created(s, "Maria Souza", "+5511911110001");
		search(s, "%").andExpect(jsonPath("$.items.length()").value(0));
		search(s, "_aria").andExpect(jsonPath("$.items.length()").value(0));
		search(s, "M_ria").andExpect(jsonPath("$.items.length()").value(0));
		search(s, "!").andExpect(jsonPath("$.items.length()").value(0));
		search(s, "Souza").andExpect(jsonPath("$.items.length()").value(1));
	}

	@Test
	void validatesTheListParameters() throws Exception {
		Session s = fx.session();
		list(s, "?limit=0").andExpect(status().isBadRequest());
		list(s, "?limit=101").andExpect(status().isBadRequest());
		list(s, "?limit=abc").andExpect(status().isBadRequest());
		list(s, "?cursor=nao-e-uuid").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("cursor"));
		search(s, "x".repeat(101)).andExpect(status().isBadRequest());
	}

	@Test
	void isolatesCompaniesAndHidesErasedPatients() throws Exception {
		Session mine = fx.session();
		Session other = fx.session();
		String id = created(mine, "Maria Souza", "+5511911110001");
		created(other, "Outra Empresa", "+5511911110001");
		list(mine, "").andExpect(jsonPath("$.items.length()").value(1));
		jdbc.update("UPDATE contacts SET erased_at = now() WHERE id = ?", UUID.fromString(id));
		list(mine, "").andExpect(jsonPath("$.items.length()").value(0));
		mvc.perform(get("/api/v1/contacts/" + id).header("Authorization", mine.bearer()))
				.andExpect(status().isNotFound());
	}

	@Test
	void theListSummarisesSessionsReceivablesSeriesAndConversations() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		UUID priced = service(s, "150.00");
		UUID free = service(s, null);
		Instant now = Instant.now();
		appointment(s, id, priced, now.plus(2, ChronoUnit.DAYS), "CONFIRMED", false);
		appointment(s, id, priced, now.plus(5, ChronoUnit.DAYS), "CONFIRMED", false);
		appointment(s, id, priced, now.minus(5, ChronoUnit.DAYS), "COMPLETED", false);
		appointment(s, id, priced, now.minus(6, ChronoUnit.DAYS), "COMPLETED", false);
		appointment(s, id, free, now.minus(7, ChronoUnit.DAYS), "COMPLETED", false);
		appointment(s, id, priced, now.minus(8, ChronoUnit.DAYS), "COMPLETED", true);
		appointment(s, id, priced, now.minus(9, ChronoUnit.DAYS), "CANCELLED", false);
		// uma confirmada no passado não é "próxima sessão"
		appointment(s, id, priced, now.minus(1, ChronoUnit.DAYS), "CONFIRMED", false);
		jdbc.update("INSERT INTO appointment_series (id, tenant_id, contact_id, service_id, weekday, start_time, "
				+ "modality, starts_on, session_count) VALUES (gen_random_uuid(), ?, ?, ?, 1, '09:00', 'ONLINE', "
				+ "current_date, 8)", s.tenant().getId(), UUID.fromString(id), priced);
		conversation(s, id);
		conversation(s, id);
		list(s, "").andExpect(status().isOk()).andExpect(jsonPath("$.items[0].appointmentCount").value(8))
				.andExpect(jsonPath("$.items[0].conversationCount").value(2))
				.andExpect(jsonPath("$.items[0].completedCount").value(4))
				// 2 × R$ 150,00 a receber; a sessão sem preço conta como sessão, com 0 centavos
				.andExpect(jsonPath("$.items[0].receivable.cents").value(30000))
				.andExpect(jsonPath("$.items[0].receivable.count").value(3))
				.andExpect(jsonPath("$.items[0].seriesLabel").value("Segundas, 09:00 · online"))
				.andExpect(jsonPath("$.items[0].nextSessionAt").isNotEmpty());
	}

	@Test
	void aPatientWithNothingHasEmptySummaries() throws Exception {
		Session s = fx.session();
		created(s, "Maria Souza", "+5511911110001");
		list(s, "").andExpect(jsonPath("$.items[0].appointmentCount").value(0))
				.andExpect(jsonPath("$.items[0].nextSessionAt").value(nullValue()))
				.andExpect(jsonPath("$.items[0].receivable.cents").value(0))
				.andExpect(jsonPath("$.items[0].receivable.count").value(0))
				.andExpect(jsonPath("$.items[0].seriesLabel").value(nullValue()));
	}

	// ───────────── detalhe ─────────────

	@Test
	void detailShowsTheLatest20ConversationsAndAppointmentsNewestFirst() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		UUID service = service(s, "100.00");
		Instant base = Instant.now().plus(1, ChronoUnit.DAYS);
		for (int i = 0; i < 22; i++) {
			appointment(s, id, service, base.plus(i * 2L, ChronoUnit.HOURS), "CONFIRMED", false);
		}
		conversation(s, id);
		mvc.perform(get("/api/v1/contacts/" + id).header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.name").value("Maria Souza")).andExpect(jsonPath("$.conversations.length()").value(1))
				.andExpect(jsonPath("$.conversations[0].status").value("OPEN"))
				.andExpect(jsonPath("$.conversations[0].mode").value("BOT"))
				.andExpect(jsonPath("$.appointments.length()").value(20))
				.andExpect(jsonPath("$.appointments[0].service.name").value("Consulta"))
				.andExpect(jsonPath("$.appointments[0].service.durationMinutes").value(50))
				.andExpect(jsonPath("$.appointments[0].source").value("ADMIN"));
		String body = mvc.perform(get("/api/v1/contacts/" + id).header("Authorization", s.bearer())).andReturn()
				.getResponse().getContentAsString();
		java.util.List<String> dates = JsonPath.read(body, "$.appointments[*].scheduledAt");
		assertThat(dates).isSortedAccordingTo(java.util.Comparator.reverseOrder());
	}

	@Test
	void detailOfAnotherCompanyOrAnInvalidIdIs404() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		mvc.perform(get("/api/v1/contacts/" + id).header("Authorization", fx.session().bearer()))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.error.message").value("Contato não encontrado"));
		mvc.perform(get("/api/v1/contacts/xyz").header("Authorization", s.bearer())).andExpect(status().isNotFound());
	}

	// ───────────── atualização ─────────────

	@Test
	void updatesNameEmailAndRuleAndNullClears() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		update(s, id, "{\"name\":\"  Maria   Lima \",\"email\":\" MARIA@X.COM \",\"paymentRule\":\"PAY_LATER\"}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Maria Lima"))
				.andExpect(jsonPath("$.email").value("maria@x.com")).andExpect(jsonPath("$.paymentRule").value("PAY_LATER"))
				.andExpect(jsonPath("$.phone").value("+5511911110001"));
		update(s, id, "{\"email\":null,\"paymentRule\":null,\"name\":null}").andExpect(status().isOk())
				.andExpect(jsonPath("$.email").value(nullValue())).andExpect(jsonPath("$.paymentRule").value(nullValue()))
				.andExpect(jsonPath("$.name").value(nullValue()));
	}

	@Test
	void thePhoneNeverChanges() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		update(s, id, "{\"phone\":\"+5511000000000\"}").andExpect(status().isBadRequest());
		update(s, id, "{\"phone\":\"+5511000000000\",\"name\":\"Maria Lima\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.phone").value("+5511911110001"));
	}

	@Test
	void validatesTheUpdateBody() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		update(s, id, "{}").andExpect(status().isBadRequest());
		update(s, id, "{\"name\":\"123\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("name"));
		update(s, id, "{\"email\":\"sem-arroba\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("email"));
		update(s, id, "{\"paymentRule\":\"NUNCA\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("paymentRule"));
		update(s, id, "{\"name\":42}").andExpect(status().isBadRequest());
	}

	@Test
	void updatingAnotherCompanysOrAnErasedContactIs404() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		update(fx.session(), id, "{\"name\":\"Invasor\"}").andExpect(status().isNotFound());
		jdbc.update("UPDATE contacts SET erased_at = now() WHERE id = ?", UUID.fromString(id));
		update(s, id, "{\"name\":\"Maria Lima\"}").andExpect(status().isNotFound());
	}

	// ───────────── exportação (LGPD) ─────────────

	@Test
	void exportsEverythingAboutThePatientAsAnAttachmentAndAudits() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		UUID service = service(s, "100.00");
		Instant now = Instant.now();
		appointment(s, id, service, now.plus(3, ChronoUnit.DAYS), "CONFIRMED", false);
		appointment(s, id, service, now.minus(3, ChronoUnit.DAYS), "COMPLETED", true);
		jdbc.update("UPDATE appointments SET notes = 'Ansiedade', meet_url = 'https://meet.example.com/a' "
				+ "WHERE contact_id = ? AND status = 'COMPLETED'", UUID.fromString(id));
		jdbc.update("INSERT INTO appointment_series (id, tenant_id, contact_id, service_id, weekday, start_time, "
				+ "modality, starts_on, session_count) VALUES (gen_random_uuid(), ?, ?, ?, 3, '14:30', 'IN_PERSON', "
				+ "current_date, 4)", s.tenant().getId(), UUID.fromString(id), service);
		mvc.perform(get("/api/v1/contacts/" + id + "/export").header("Authorization", s.bearer()))
				.andExpect(status().isOk())
				.andExpect(header().string("Content-Disposition", "attachment; filename=\"paciente-" + id + ".json\""))
				.andExpect(jsonPath("$.exportedAt").isNotEmpty())
				.andExpect(jsonPath("$.contact.name").value("Maria Souza"))
				.andExpect(jsonPath("$.contact.phone").value("+5511911110001"))
				.andExpect(jsonPath("$.appointments.length()").value(2))
				// em ordem de horário: a realizada (passado) vem antes da confirmada
				.andExpect(jsonPath("$.appointments[0].status").value("COMPLETED"))
				.andExpect(jsonPath("$.appointments[0].notes").value("Ansiedade"))
				.andExpect(jsonPath("$.appointments[0].paid").value(true))
				.andExpect(jsonPath("$.appointments[0].meetUrl").value("https://meet.example.com/a"))
				.andExpect(jsonPath("$.appointments[1].status").value("CONFIRMED"))
				.andExpect(jsonPath("$.series.length()").value(1)).andExpect(jsonPath("$.series[0].weekday").value(3))
				.andExpect(jsonPath("$.series[0].startTime").value("14:30"))
				.andExpect(jsonPath("$.series[0].sessionCount").value(4))
				.andExpect(jsonPath("$.series[0].endedAt").value(nullValue()));
		assertThat(fx.auditCount("contact.exported", s.user().getId())).isEqualTo(1);
	}

	@Test
	void exportOfAnotherCompanyOrAnErasedPatientIs404AndLeavesNoAudit() throws Exception {
		Session s = fx.session();
		String id = created(s, "Maria Souza", "+5511911110001");
		mvc.perform(get("/api/v1/contacts/" + id + "/export").header("Authorization", fx.session().bearer()))
				.andExpect(status().isNotFound());
		jdbc.update("UPDATE contacts SET erased_at = now() WHERE id = ?", UUID.fromString(id));
		mvc.perform(get("/api/v1/contacts/" + id + "/export").header("Authorization", s.bearer()))
				.andExpect(status().isNotFound());
		assertThat(fx.auditCount("contact.exported", s.user().getId())).isZero();
	}
}
