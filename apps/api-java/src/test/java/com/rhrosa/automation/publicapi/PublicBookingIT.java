package com.rhrosa.automation.publicapi;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.rhrosa.automation.mail.MailMessage;
import com.rhrosa.automation.support.PostgresIT;
import com.rhrosa.automation.support.PublicFixtures;
import com.rhrosa.automation.support.PublicFixtures.Psychologist;
import com.rhrosa.automation.support.RecordingMailer;
import com.rhrosa.automation.tenant.Tenant;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class PublicBookingIT extends PostgresIT {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@Autowired
	MockMvc mvc;
	@Autowired
	PublicFixtures fx;
	@Autowired
	JdbcTemplate jdbc;
	@Autowired
	RecordingMailer mailer;

	@BeforeEach
	void clean() {
		mailer.reset();
		jdbc.update("DELETE FROM rate_limits");
	}

	private JsonNode json(MvcResult r) throws Exception {
		return JSON.readTree(r.getResponse().getContentAsString());
	}

	/** Primeiro horário livre que a própria API pública oferece (pulando {@code skip} horários). */
	private String firstSlot(Psychologist p, int skip) throws Exception {
		JsonNode dates = json(mvc.perform(get(p.base() + "/available-dates").param("serviceId", p.serviceId().toString()))
				.andExpect(status().isOk()).andReturn()).get("dates");
		List<String> slots = new ArrayList<>();
		for (JsonNode date : dates) {
			JsonNode day = json(mvc.perform(get(p.base() + "/availability").param("serviceId", p.serviceId().toString())
					.param("date", date.asString())).andExpect(status().isOk()).andReturn());
			day.get("slots").forEach(s -> slots.add(s.get("startsAt").asString()));
			if (slots.size() > skip) {
				break;
			}
		}
		return slots.get(skip);
	}

	private String firstSlot(Psychologist p) throws Exception {
		return firstSlot(p, 0);
	}

	private static String body(Psychologist p, String startsAt, Map<String, ?> over) {
		Map<String, Object> m = new java.util.LinkedHashMap<>();
		m.put("serviceId", p.serviceId().toString());
		m.put("startsAt", startsAt);
		m.put("modality", "IN_PERSON");
		m.put("name", "Maria Silva");
		m.put("phone", PublicFixtures.phone());
		m.put("email", "maria." + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com");
		m.putAll(over);
		return JSON.writeValueAsString(m);
	}

	private static String body(Psychologist p, String startsAt) {
		return body(p, startsAt, Map.of());
	}

	private MockHttpServletRequestBuilder request(Psychologist p, String json) {
		return post(p.base() + "/requests").contentType(MediaType.APPLICATION_JSON).content(json);
	}

	private int count(UUID tenantId, String status) {
		return jdbc.queryForObject("SELECT count(*) FROM appointments WHERE tenant_id = ? AND status::text = ?", Integer.class,
				tenantId, status);
	}

	private int count(UUID tenantId) {
		return jdbc.queryForObject("SELECT count(*) FROM appointments WHERE tenant_id = ?", Integer.class, tenantId);
	}

	@Test
	void showsTheProfileWithoutPatientData() throws Exception {
		Psychologist p = fx.psychologist();
		MvcResult res = mvc.perform(get(p.base())).andExpect(status().isOk()).andExpect(jsonPath("$.slug").value(p.slug()))
				.andExpect(jsonPath("$.timezone").value("America/Sao_Paulo")).andExpect(jsonPath("$.horizonDays").value(14))
				.andExpect(jsonPath("$.services.length()").value(1)).andExpect(jsonPath("$.services[0].name").value("Sessão"))
				.andExpect(jsonPath("$.services[0].durationMinutes").value(50)).andReturn();
		Set<String> keys = new HashSet<>();
		json(res).propertyNames().forEach(keys::add);
		assertThat(keys).containsExactlyInAnyOrder("name", "slug", "timezone", "horizonDays", "services");
	}

	@Test
	void offersOnlySlotsInsideTheGridAfterTheMinimumLeadAndInsideTheWindow() throws Exception {
		Psychologist p = fx.psychologist();
		Instant first = Instant.parse(firstSlot(p));
		assertThat(Duration.between(Instant.now(), first)).isGreaterThanOrEqualTo(Duration.ofMinutes(120))
				.isLessThan(Duration.ofDays(15));
	}

	@Test
	void aSlotWithAPendingRequestStopsBeingOffered() throws Exception {
		Psychologist p = fx.psychologist();
		String first = firstSlot(p);
		mvc.perform(request(p, body(p, first))).andExpect(status().isAccepted());
		assertThat(firstSlot(p)).isNotEqualTo(first);
	}

	@Test
	void createsAPendingPublicLinkRequestAndNotifiesPatientAndPsychologist() throws Exception {
		Psychologist p = fx.psychologist();
		String first = firstSlot(p);
		String email = "paciente." + UUID.randomUUID().toString().substring(0, 8) + "@exemplo.com";
		mvc.perform(request(p, body(p, first, Map.of("email", email)))).andExpect(status().isAccepted())
				.andExpect(jsonPath("$.ok").value(true));

		Map<String, Object> row = jdbc.queryForMap("SELECT status::text AS status, source::text AS source, notes, "
				+ "modality::text AS modality, scheduled_at FROM appointments WHERE tenant_id = ?", p.tenantId());
		assertThat(row).containsEntry("status", "PENDING").containsEntry("source", "PUBLIC_LINK")
				.containsEntry("modality", "IN_PERSON").containsEntry("notes", null);
		assertThat(((java.sql.Timestamp) row.get("scheduled_at")).toInstant()).isEqualTo(Instant.parse(first));

		await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
			assertThat(mailer.sentTo(email)).extracting(MailMessage::subject).containsExactly("Recebemos o seu pedido de horário");
			assertThat(mailer.sentTo(p.adminEmail())).extracting(MailMessage::subject).containsExactly("Novo pedido de horário");
		});
		assertThat(mailer.sentTo(p.adminEmail()).get(0).text()).contains("/painel/pedidos");
	}

	@Test
	void twoSimultaneousRequestsForTheSameSlotGive202And409NeverA500() throws Exception {
		Psychologist p = fx.psychologist();
		String first = firstSlot(p);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			Callable<MvcResult> call = () -> mvc.perform(request(p, body(p, first))).andReturn();
			Future<MvcResult> a = pool.submit(call);
			Future<MvcResult> b = pool.submit(call);
			List<MvcResult> results = List.of(a.get(), b.get());
			assertThat(results.stream().map(r -> r.getResponse().getStatus()).toList()).containsExactlyInAnyOrder(202, 409);
			MvcResult conflict = results.stream().filter(r -> r.getResponse().getStatus() == 409).findFirst().orElseThrow();
			assertThat(json(conflict).get("error").get("code").asString()).isEqualTo("SLOT_UNAVAILABLE");
			assertThat(count(p.tenantId())).isEqualTo(1);
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	void sameAnswerForAKnownPhoneAndANewOne() throws Exception {
		Psychologist p = fx.psychologist();
		String known = PublicFixtures.phone();
		fx.patient(p.tenantId(), known, "Já Paciente", "ja@exemplo.com");
		MvcResult a = mvc.perform(request(p, body(p, firstSlot(p), Map.of("phone", known)))).andExpect(status().isAccepted())
				.andReturn();
		MvcResult b = mvc.perform(request(p, body(p, firstSlot(p)))).andExpect(status().isAccepted()).andReturn();
		assertThat(b.getResponse().getContentAsString()).isEqualTo(a.getResponse().getContentAsString());
	}

	@Test
	void anExistingRecordKeepsItsNameAndEmailAndAnEmptyEmailIsFilled() throws Exception {
		Psychologist p = fx.psychologist();
		String withEmail = PublicFixtures.phone();
		String withoutEmail = PublicFixtures.phone();
		fx.patient(p.tenantId(), withEmail, "Nome Original", "original@exemplo.com");
		fx.patient(p.tenantId(), withoutEmail, "Sem Email", null);

		mvc.perform(request(p, body(p, firstSlot(p), Map.of("phone", withEmail, "name", "Outro Nome", "email", "novo@exemplo.com"))))
				.andExpect(status().isAccepted());
		mvc.perform(request(p, body(p, firstSlot(p, 1), Map.of("phone", withoutEmail, "email", "digitado@exemplo.com"))))
				.andExpect(status().isAccepted());

		Map<String, Object> a = jdbc.queryForMap("SELECT name, email FROM contacts WHERE tenant_id = ? AND phone = ?", p.tenantId(), withEmail);
		Map<String, Object> b = jdbc.queryForMap("SELECT name, email FROM contacts WHERE tenant_id = ? AND phone = ?", p.tenantId(), withoutEmail);
		assertThat(a).containsEntry("name", "Nome Original").containsEntry("email", "original@exemplo.com");
		assertThat(b).containsEntry("name", "Sem Email").containsEntry("email", "digitado@exemplo.com");
		// O aviso vai para o e-mail do cadastro, não para o digitado.
		await().atMost(Duration.ofSeconds(5)).until(() -> !mailer.sentTo("original@exemplo.com").isEmpty());
		assertThat(mailer.sentTo("novo@exemplo.com")).isEmpty();
	}

	@Test
	void aFilledHoneypotAndAThirdPendingRequestFromTheSamePhoneAnswer202WithoutCreatingAnything() throws Exception {
		Psychologist p = fx.psychologist();
		mvc.perform(request(p, body(p, firstSlot(p), Map.of("website", "http://spam")))).andExpect(status().isAccepted())
				.andExpect(jsonPath("$.ok").value(true));
		assertThat(count(p.tenantId())).isZero();

		String phone = PublicFixtures.phone();
		for (int i = 0; i < 3; i++) {
			mvc.perform(request(p, body(p, firstSlot(p, i), Map.of("phone", phone)))).andExpect(status().isAccepted());
		}
		assertThat(count(p.tenantId(), "PENDING")).isEqualTo(2);
	}

	@Test
	void theSame404ForUnknownNotPsychologistLinkOffAndExpiredSubscription() throws Exception {
		Psychologist off = fx.company(Tenant.BusinessType.PSYCHOLOGIST, false);
		Psychologist clinic = fx.company(Tenant.BusinessType.CLINIC, true);
		Psychologist expired = fx.psychologist();
		jdbc.update("INSERT INTO subscriptions (tenant_id, trial_ends_at, updated_at) VALUES (?, now() - interval '1 day', now())",
				expired.tenantId());

		Set<String> bodies = new HashSet<>();
		for (String path : List.of("/api/v1/public/psychologists/nao-existe-xyz", off.base(), clinic.base(), expired.base())) {
			MvcResult r = mvc.perform(get(path)).andExpect(status().isNotFound()).andReturn();
			JsonNode error = json(r).get("error");
			bodies.add(error.get("code").asString() + "|" + error.get("message").asString());
		}
		assertThat(bodies).hasSize(1);
		mvc.perform(request(off, body(off, Instant.now().plus(Duration.ofDays(5)).toString()))).andExpect(status().isNotFound());
	}

	@Test
	void aTrialThatIsStillRunningDoesNotBlockTheLink() throws Exception {
		Psychologist p = fx.psychologist();
		jdbc.update("INSERT INTO subscriptions (tenant_id, trial_ends_at, updated_at) VALUES (?, now() + interval '5 days', now())",
				p.tenantId());
		mvc.perform(get(p.base())).andExpect(status().isOk());
	}

	@Test
	void slotsOutsideTheGridInThePastTooSoonOrBeyondTheWindowCreateNothing() throws Exception {
		Psychologist p = fx.psychologist();
		Instant first = Instant.parse(firstSlot(p));
		List<String> bad = List.of(first.plus(Duration.ofMinutes(15)).toString(), Instant.now().minus(Duration.ofDays(1)).toString(),
				Instant.now().plus(Duration.ofMinutes(30)).toString(), first.plus(Duration.ofDays(60)).toString());
		for (String startsAt : bad) {
			int code = mvc.perform(request(p, body(p, startsAt))).andReturn().getResponse().getStatus();
			assertThat(code).isIn(400, 409);
		}
		assertThat(count(p.tenantId())).isZero();
	}

	@Test
	void refusesNamesWithDigitsOrSymbolsPhonesWithLettersAndEmailsWithoutADomain() throws Exception {
		Psychologist p = fx.psychologist();
		String slot = firstSlot(p);
		List<Map<String, String>> cases = List.of(Map.of("name", "Maria 2"), Map.of("name", "@@@@"), Map.of("name", "Maria <b>"),
				Map.of("phone", "+55asdasdasdasd"), Map.of("phone", "+5511abc990001"), Map.of("email", "maria@semponto"),
				Map.of("email", "maria silva@exemplo.com"));
		for (Map<String, String> over : cases) {
			mvc.perform(request(p, body(p, slot, over))).andExpect(status().isBadRequest());
		}
		assertThat(count(p.tenantId())).isZero();
	}

	@Test
	void anInvalidServiceOrDateIs400AndAnUnknownServiceIs404() throws Exception {
		Psychologist p = fx.psychologist();
		mvc.perform(get(p.base() + "/available-dates").param("serviceId", "nao-e-uuid")).andExpect(status().isBadRequest());
		mvc.perform(get(p.base() + "/availability").param("serviceId", p.serviceId().toString()).param("date", "31/12/2026"))
				.andExpect(status().isBadRequest());
		mvc.perform(get(p.base() + "/available-dates").param("serviceId", UUID.randomUUID().toString()))
				.andExpect(status().isNotFound());
	}

	@Test
	void askingForASlotHeldByAnExpiredRequestFreesItAndWorksOnTheFirstTry() throws Exception {
		Psychologist p = fx.psychologist();
		String first = firstSlot(p);
		UUID contact = fx.patient(p.tenantId(), "antigo@exemplo.com");
		fx.appointment(p.tenantId(), contact, p.serviceId(), Instant.parse(first), "PENDING", "IN_PERSON", null, null,
				Instant.now().minus(Duration.ofHours(49)));

		mvc.perform(request(p, body(p, first))).andExpect(status().isAccepted());
		assertThat(count(p.tenantId(), "PENDING")).isEqualTo(1);
		assertThat(count(p.tenantId(), "EXPIRED")).isEqualTo(1);
	}

	@Test
	void theEleventhRequestFromTheSameIpInAnHourIs429() throws Exception {
		Psychologist p = fx.psychologist();
		int last = 0;
		for (int i = 0; i < 11; i++) {
			// Honeypot: não cria nada, mas conta no limite de IP.
			last = mvc.perform(request(p, body(p, Instant.now().toString(), Map.of("website", "x")))).andReturn().getResponse()
					.getStatus();
		}
		assertThat(last).isEqualTo(429);
	}
}
