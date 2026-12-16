package com.rhrosa.automation.faq;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

class FaqIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;

	private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder req, Session s,
			String json) throws Exception {
		return mvc.perform(req.header("Authorization", s.bearer()).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private String createdId(Session s, String json) throws Exception {
		String body = send(post("/api/v1/faq"), s, json).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		return body.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
	}

	@Test
	void createsManualQuestionsAppendedToTheEnd() throws Exception {
		Session s = fx.sessionWithSettings();
		send(post("/api/v1/faq"), s, "{\"title\":\" Endereço \",\"answer\":\"Rua A, 1\",\"keywords\":[\" onde fica \"]}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.title").value("Endereço"))
				.andExpect(jsonPath("$.answer").value("Rua A, 1")).andExpect(jsonPath("$.keywords[0]").value("onde fica"))
				.andExpect(jsonPath("$.source").value("MANUAL")).andExpect(jsonPath("$.active").value(true))
				.andExpect(jsonPath("$.sortOrder").value(0));
		send(post("/api/v1/faq"), s, "{\"title\":\"Preço\",\"answer\":\"R$ 100\"}")
				.andExpect(jsonPath("$.sortOrder").value(1)).andExpect(jsonPath("$.keywords.length()").value(0));
	}

	@Test
	void validatesTheCreateBody() throws Exception {
		Session s = fx.sessionWithSettings();
		send(post("/api/v1/faq"), s, "{\"title\":\"" + "x".repeat(25) + "\",\"answer\":\"\"}")
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.error.details[?(@.path=='title')]").exists())
				.andExpect(jsonPath("$.error.details[?(@.path=='answer')]").exists());
	}

	@Test
	void autoAnswersShowTodaysBotTextAndFollowTheData() throws Exception {
		Session s = fx.sessionWithSettings();
		fx.addAutoFaq(s.tenant());
		send(post("/api/v1/services"), s, "{\"name\":\"Consulta\",\"durationMinutes\":50,\"price\":200}")
				.andExpect(status().isOk());
		send(post("/api/v1/services"), s, "{\"name\":\"Inativa\",\"durationMinutes\":50,\"active\":false}")
				.andExpect(status().isOk());
		mvc.perform(get("/api/v1/faq").header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].title").value("Horário de funcionamento"))
				.andExpect(jsonPath("$.items[0].answer").value(org.hamcrest.Matchers
						.containsString("Seg a sex: 08:00–12:00 e 13:00–18:00\nSáb a dom: fechado")))
				.andExpect(jsonPath("$.items[1].answer").value("• Consulta (50 min) — R$\u00a0200,00"));
	}

	@Test
	void updatesTitleAnswerKeywordsAndActive() throws Exception {
		Session s = fx.sessionWithSettings();
		String id = createdId(s, "{\"title\":\"A\",\"answer\":\"a\"}");
		send(patch("/api/v1/faq/" + id), s, "{\"answer\":\"nova\",\"keywords\":[\"x\",\"y\"],\"active\":false}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.answer").value("nova"))
				.andExpect(jsonPath("$.keywords.length()").value(2)).andExpect(jsonPath("$.active").value(false))
				.andExpect(jsonPath("$.title").value("A"));
		send(patch("/api/v1/faq/" + id), s, "{}").andExpect(status().isBadRequest());
		send(patch("/api/v1/faq/" + id), s, "{\"title\":\"\"}").andExpect(status().isBadRequest());
	}

	@Test
	void automaticAnswersOnlyAcceptActiveSortOrderAndKeywords() throws Exception {
		Session s = fx.sessionWithSettings();
		fx.addAutoFaq(s.tenant());
		String id = mvc.perform(get("/api/v1/faq").header("Authorization", s.bearer())).andReturn().getResponse()
				.getContentAsString().replaceAll("^\\{\"items\":\\[\\{\"id\":\"([^\"]+)\".*", "$1");
		send(patch("/api/v1/faq/" + id), s, "{\"answer\":\"mudei\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details[0].path").value("answer"));
		send(patch("/api/v1/faq/" + id), s, "{\"active\":false,\"keywords\":[\"abre\"],\"sortOrder\":5}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));
	}

	@Test
	void removesManualQuestionsWithAuditAndRefusesAutomaticOnes() throws Exception {
		Session s = fx.sessionWithSettings();
		fx.addAutoFaq(s.tenant());
		String id = createdId(s, "{\"title\":\"Apagar\",\"answer\":\"x\"}");
		mvc.perform(delete("/api/v1/faq/" + id).header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.ok").value(true));
		mvc.perform(delete("/api/v1/faq/" + id).header("Authorization", s.bearer())).andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Pergunta não encontrado"));
		org.assertj.core.api.Assertions.assertThat(fx.auditCount("faq.deleted", s.user().getId())).isEqualTo(1);
		String autoId = mvc.perform(get("/api/v1/faq").header("Authorization", s.bearer())).andReturn().getResponse()
				.getContentAsString().replaceAll("^\\{\"items\":\\[\\{\"id\":\"([^\"]+)\".*", "$1");
		mvc.perform(delete("/api/v1/faq/" + autoId).header("Authorization", s.bearer()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("CONFLICT"));
	}

	@Test
	void aCompanyNeverSeesOrChangesAnotherCompanysQuestions() throws Exception {
		Session a = fx.sessionWithSettings();
		Session b = fx.sessionWithSettings();
		String idA = createdId(a, "{\"title\":\"Da A\",\"answer\":\"x\"}");
		mvc.perform(get("/api/v1/faq").header("Authorization", b.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(0));
		send(patch("/api/v1/faq/" + idA), b, "{\"active\":false}").andExpect(status().isNotFound());
		mvc.perform(delete("/api/v1/faq/" + idA).header("Authorization", b.bearer())).andExpect(status().isNotFound());
	}
}
