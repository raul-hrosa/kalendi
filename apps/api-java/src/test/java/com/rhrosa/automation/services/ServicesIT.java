package com.rhrosa.automation.services;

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

class ServicesIT extends PostgresIT {

	@Autowired
	MockMvc mvc;
	@Autowired
	AuthFixtures fx;

	private ResultActions create(Session s, String json) throws Exception {
		return mvc.perform(post("/api/v1/services").header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private ResultActions update(Session s, String id, String json) throws Exception {
		return mvc.perform(patch("/api/v1/services/" + id).header("Authorization", s.bearer())
				.contentType(MediaType.APPLICATION_JSON).content(json));
	}

	private String createdId(Session s, String json) throws Exception {
		String body = create(s, json).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return body.replaceAll(".*\"id\":\"([^\"]+)\".*", "$1");
	}

	@Test
	void needsALogin() throws Exception {
		mvc.perform(get("/api/v1/services")).andExpect(status().isUnauthorized());
	}

	@Test
	void createsWithDefaultsAndAppendsToTheEndOfTheList() throws Exception {
		Session s = fx.session();
		create(s, "{\"name\":\"  Consulta  \",\"durationMinutes\":50,\"price\":250.555}")
				.andExpect(status().isOk()).andExpect(jsonPath("$.name").value("Consulta"))
				.andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.price").value(250.56)).andExpect(jsonPath("$.active").value(true))
				.andExpect(jsonPath("$.sortOrder").value(0))
				.andExpect(jsonPath("$.createdAt").value(org.hamcrest.Matchers
						.matchesPattern("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}Z")));
		create(s, "{\"name\":\"Retorno\",\"description\":\"   \",\"durationMinutes\":30}")
				.andExpect(jsonPath("$.sortOrder").value(1)).andExpect(jsonPath("$.description")
						.value(org.hamcrest.Matchers.nullValue()));
	}

	@Test
	void listsInTheBotOrderIncludingInactive() throws Exception {
		Session s = fx.session();
		create(s, "{\"name\":\"B\",\"durationMinutes\":30,\"sortOrder\":2}");
		create(s, "{\"name\":\"A\",\"durationMinutes\":30,\"sortOrder\":1,\"active\":false}");
		create(s, "{\"name\":\"C\",\"durationMinutes\":30,\"sortOrder\":1}");
		mvc.perform(get("/api/v1/services").header("Authorization", s.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(3)).andExpect(jsonPath("$.items[0].name").value("A"))
				.andExpect(jsonPath("$.items[0].active").value(false))
				.andExpect(jsonPath("$.items[1].name").value("C")).andExpect(jsonPath("$.items[2].name").value("B"));
	}

	@Test
	void rejectsInvalidInputWithFieldPaths() throws Exception {
		Session s = fx.session();
		create(s, "{\"name\":\"" + "x".repeat(25) + "\",\"durationMinutes\":4}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.error.details[?(@.path=='name')]").exists())
				.andExpect(jsonPath("$.error.details[?(@.path=='durationMinutes')]").exists());
		create(s, "{\"name\":\"ok\",\"durationMinutes\":481}").andExpect(status().isBadRequest());
		create(s, "{\"name\":\"ok\",\"durationMinutes\":30,\"price\":-1}").andExpect(status().isBadRequest());
		create(s, "{\"durationMinutes\":30}").andExpect(status().isBadRequest());
	}

	@Test
	void updatesOnlyTheGivenFieldsAndNullClearsDescriptionAndPrice() throws Exception {
		Session s = fx.session();
		String id = createdId(s, "{\"name\":\"Consulta\",\"description\":\"Primeira\",\"durationMinutes\":50,\"price\":100}");
		update(s, id, "{\"active\":false}").andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false))
				.andExpect(jsonPath("$.name").value("Consulta")).andExpect(jsonPath("$.price").value(100.0));
		update(s, id, "{\"description\":null,\"price\":null,\"durationMinutes\":45}").andExpect(status().isOk())
				.andExpect(jsonPath("$.description").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.price").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.durationMinutes").value(45));
	}

	@Test
	void updateValidatesAndRequiresAtLeastOneField() throws Exception {
		Session s = fx.session();
		String id = createdId(s, "{\"name\":\"Consulta\",\"durationMinutes\":50}");
		update(s, id, "{}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
		update(s, id, "{\"durationMinutes\":1,\"name\":\"\"}").andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error.details.length()").value(2));
		update(s, id, "{\"active\":\"sim\"}").andExpect(status().isBadRequest());
	}

	@Test
	void unknownAndMalformedIdsAreNotFound() throws Exception {
		Session s = fx.session();
		update(s, "00000000-0000-4000-8000-000000000000", "{\"active\":true}").andExpect(status().isNotFound())
				.andExpect(jsonPath("$.error.message").value("Serviço não encontrado"));
		update(s, "nao-uuid", "{\"active\":true}").andExpect(status().isNotFound());
	}

	@Test
	void aCompanyNeverSeesOrChangesAnotherCompanysServices() throws Exception {
		Session a = fx.session();
		Session b = fx.session();
		String idA = createdId(a, "{\"name\":\"Da A\",\"durationMinutes\":30}");
		mvc.perform(get("/api/v1/services").header("Authorization", b.bearer())).andExpect(status().isOk())
				.andExpect(jsonPath("$.items.length()").value(0));
		update(b, idA, "{\"active\":false}").andExpect(status().isNotFound());
		mvc.perform(get("/api/v1/services").header("Authorization", a.bearer()))
				.andExpect(jsonPath("$.items[0].active").value(true));
	}
}
