package com.rhrosa.automation.settings;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.rhrosa.automation.support.AuthFixtures;
import com.rhrosa.automation.support.AuthFixtures.Session;
import com.rhrosa.automation.support.PostgresIT;

class SettingsIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;

	private ResultActions update(Session s, String json) throws Exception {
		return mvc.perform(patch("/api/v1/settings").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	@Test
	void returnsTenantSettingsWithDefaultMessagesApplied() throws Exception {
		Session s = fx.sessionWithSettings();
		mvc.perform(get("/api/v1/settings").header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.tenant.id").value(s.tenant().getId().toString()))
				.andExpect(jsonPath("$.tenant.status").value("ACTIVE"))
				.andExpect(jsonPath("$.tenant.timezone").value("America/Sao_Paulo"))
				.andExpect(jsonPath("$.businessHours.mon[0].start").value("08:00"))
				.andExpect(jsonPath("$.businessHours.sat.length()").value(0))
				.andExpect(jsonPath("$.slotIntervalMinutes").value(30)).andExpect(jsonPath("$.minLeadMinutes").value(120))
				.andExpect(jsonPath("$.bookingHorizonDays").value(14))
				.andExpect(jsonPath("$.inactivityTimeoutMinutes").value(30))
				.andExpect(jsonPath("$.messages.welcome").value("Olá! Seja bem-vindo à {tenantName}. Como posso ajudar?"))
				.andExpect(jsonPath("$.defaultPaymentRule").value("PAY_LATER"))
				.andExpect(jsonPath("$.publicBookingEnabled").value(false))
				.andExpect(jsonPath("$.vocabulary.appointment").value("consulta"))
				.andExpect(jsonPath("$.simulatorEnabled").value(true))
				.andExpect(jsonPath("$.simulatorAccessCodeRequired").value(false))
				.andExpect(jsonPath("$.updatedAt").value(org.hamcrest.Matchers
						.matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z")));
	}

	@Test
	void updatesNameAgendaParametersAndPublicBooking() throws Exception {
		Session s = fx.sessionWithSettings();
		update(s, "{\"name\":\"  Clínica Nova  \",\"slotIntervalMinutes\":60,\"minLeadMinutes\":0,"
				+ "\"bookingHorizonDays\":30,\"defaultPaymentRule\":\"PAY_AT_SESSION\",\"publicBookingEnabled\":true}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.tenant.name").value("Clínica Nova"))
				.andExpect(jsonPath("$.slotIntervalMinutes").value(60)).andExpect(jsonPath("$.minLeadMinutes").value(0))
				.andExpect(jsonPath("$.bookingHorizonDays").value(30))
				.andExpect(jsonPath("$.defaultPaymentRule").value("PAY_AT_SESSION"))
				.andExpect(jsonPath("$.publicBookingEnabled").value(true))
				.andExpect(jsonPath("$.inactivityTimeoutMinutes").value(30));
		org.assertj.core.api.Assertions.assertThat(fx.auditCount("settings.updated", s.user().getId())).isEqualTo(1);
	}

	@Test
	void updatesBusinessHours() throws Exception {
		Session s = fx.sessionWithSettings();
		String week = "{\"mon\":[{\"start\":\"09:00\",\"end\":\"17:00\"}],\"tue\":[],\"wed\":[],\"thu\":[],\"fri\":[],\"sat\":[],\"sun\":[]}";
		update(s, "{\"businessHours\":" + week + "}").andExpect(status().isOk())
				.andExpect(jsonPath("$.businessHours.mon[0].end").value("17:00"))
				.andExpect(jsonPath("$.businessHours.tue.length()").value(0));
	}

	@Test
	void rejectsInvalidBusinessHours() throws Exception {
		Session s = fx.sessionWithSettings();
		String overlap = "{\"mon\":[{\"start\":\"09:00\",\"end\":\"12:00\"},{\"start\":\"11:00\",\"end\":\"14:00\"}],\"tue\":[],\"wed\":[],\"thu\":[],\"fri\":[],\"sat\":[],\"sun\":[]}";
		update(s, "{\"businessHours\":" + overlap + "}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].message").value("Os blocos do dia não podem se sobrepor"));
		String backwards = "{\"mon\":[{\"start\":\"12:00\",\"end\":\"09:00\"}],\"tue\":[],\"wed\":[],\"thu\":[],\"fri\":[],\"sat\":[],\"sun\":[]}";
		update(s, "{\"businessHours\":" + backwards + "}").andExpect(status().isBadRequest());
		String badFormat = "{\"mon\":[{\"start\":\"9h\",\"end\":\"12:00\"}],\"tue\":[],\"wed\":[],\"thu\":[],\"fri\":[],\"sat\":[],\"sun\":[]}";
		update(s, "{\"businessHours\":" + badFormat + "}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].message").value("Use o formato HH:MM"));
		update(s, "{\"businessHours\":{\"mon\":[]}}").andExpect(status().isBadRequest());
	}

	@Test
	void messagesAreMergedAndOnlyTheSentOnesChange() throws Exception {
		Session s = fx.sessionWithSettings();
		update(s, "{\"messages\":{\"welcome\":\"Oi, {tenantName}!\"}}").andExpect(status().isOk())
				.andExpect(jsonPath("$.messages.welcome").value("Oi, {tenantName}!"))
				.andExpect(jsonPath("$.messages.handoff").value("Certo! Um atendente vai falar com você em breve."));
		update(s, "{\"messages\":{\"handoff\":\"Já te chamo.\"}}").andExpect(status().isOk())
				.andExpect(jsonPath("$.messages.welcome").value("Oi, {tenantName}!"))
				.andExpect(jsonPath("$.messages.handoff").value("Já te chamo."));
		update(s, "{\"messages\":{\"welcome\":\"\"}}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("messages.welcome"));
	}

	@Test
	void validatesLimitsAndRejectsUnknownKeysAndEmptyBodies() throws Exception {
		Session s = fx.sessionWithSettings();
		update(s, "{\"slotIntervalMinutes\":4}").andExpect(status().isBadRequest());
		update(s, "{\"bookingHorizonDays\":91}").andExpect(status().isBadRequest());
		update(s, "{\"name\":\"A\"}").andExpect(status().isBadRequest());
		update(s, "{\"defaultPaymentRule\":\"NUNCA\"}").andExpect(status().isBadRequest());
		update(s, "{\"simulatorEnabled\":false}").andExpect(status().isBadRequest());
		update(s, "{\"slug\":\"outro\"}").andExpect(status().isBadRequest());
		update(s, "{}").andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
		mvc.perform(get("/api/v1/settings").header("Authorization", s.bearer()))
				.andExpect(jsonPath("$.slotIntervalMinutes").value(30));
	}

	@Test
	void aFailedUpdateChangesNothing() throws Exception {
		Session s = fx.sessionWithSettings();
		update(s, "{\"name\":\"Nome Novo\",\"slotIntervalMinutes\":1}").andExpect(status().isBadRequest());
		mvc.perform(get("/api/v1/settings").header("Authorization", s.bearer()))
				.andExpect(jsonPath("$.tenant.name").value(s.tenant().getName()));
	}

	@Test
	void eachCompanySeesOnlyItsOwnSettings() throws Exception {
		Session a = fx.sessionWithSettings();
		Session b = fx.sessionWithSettings();
		update(a, "{\"name\":\"Só da A\"}").andExpect(status().isOk());
		mvc.perform(get("/api/v1/settings").header("Authorization", b.bearer()))
				.andExpect(jsonPath("$.tenant.id").value(b.tenant().getId().toString()))
				.andExpect(jsonPath("$.tenant.name").value(b.tenant().getName()));
	}
}
