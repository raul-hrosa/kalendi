package com.rhrosa.automation.common.error;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import com.rhrosa.automation.TestcontainersConfiguration;
import com.rhrosa.automation.support.PostgresIT;

/**
 * Erros que escapam do MVC (ex.: o firewall rejeita o caminho) viram um "error dispatch" do container.
 * MockMvc não faz esse redirecionamento, então este teste usa um servidor de verdade.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = { PostgresIT.JWT_SECRET,
		PostgresIT.SIMULATOR_SECRET })
@Import(TestcontainersConfiguration.class)
class ErrorDispatchIT {

	private static final HttpClient CLIENT = HttpClient.newHttpClient();

	@LocalServerPort
	int port;

	private HttpResponse<String> get(String path) throws Exception {
		return CLIENT.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.GET().build(), HttpResponse.BodyHandlers.ofString());
	}

	@Test
	void firewallRejectionIs400WithApiErrorNotFourOhOne() throws Exception {
		// ";" no caminho é recusado pelo StrictHttpFirewall antes de chegar a qualquer controller.
		var response = get("/api/v1/a;x=1");

		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).contains("\"code\":\"VALIDATION_FAILED\"").doesNotContain("timestamp");
		assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(v -> assertThat(v).contains("json"));
	}

	@Test
	void unknownPublicPathIs401WithApiError() throws Exception {
		var response = get("/api/v1/nao-existe");

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(response.body()).contains("\"code\":\"UNAUTHORIZED\"");
	}
}
