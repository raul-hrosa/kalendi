package com.rhrosa.automation.billing;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Cobrança recorrente pelo Asaas (API v3), com o cliente HTTP do JDK. Cada chamada tem 10 s de prazo. */
public class AsaasGateway implements BillingGateway {

	private static final Logger LOG = LoggerFactory.getLogger(AsaasGateway.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private final String apiKey;
	private final String baseUrl;

	public AsaasGateway(String apiKey, String baseUrl) {
		this.apiKey = apiKey;
		this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
	}

	@Override
	public Created createSubscription(NewSubscription input) {
		Map<String, Object> customerBody = new LinkedHashMap<>();
		customerBody.put("name", input.name());
		customerBody.put("email", input.email());
		customerBody.put("externalReference", input.tenantId().toString());
		customerBody.put("notificationDisabled", false);
		String customerId = id(call("POST", "/customers", customerBody));

		Map<String, Object> subscriptionBody = new LinkedHashMap<>();
		subscriptionBody.put("customer", customerId);
		subscriptionBody.put("billingType", "UNDEFINED");
		subscriptionBody.put("value", input.priceCents() / 100.0);
		subscriptionBody.put("nextDueDate", LocalDate.now(ZoneOffset.UTC).toString());
		subscriptionBody.put("cycle", "MONTHLY");
		subscriptionBody.put("description", "Agenda Psi — plano " + input.planName());
		subscriptionBody.put("externalReference", input.tenantId().toString());
		String subscriptionId = id(call("POST", "/subscriptions", subscriptionBody));

		JsonNode payments = call("GET", "/subscriptions/" + subscriptionId + "/payments", null);
		JsonNode first = payments.path("data").path(0).path("invoiceUrl");
		if (!first.isString() || first.asString().isBlank()) {
			throw BillingUnavailable.exception();
		}
		return new Created(customerId, subscriptionId, first.asString());
	}

	@Override
	public void cancel(String subscriptionId) {
		call("DELETE", "/subscriptions/" + subscriptionId, null);
	}

	@Override
	public void updateValue(String subscriptionId, int priceCents) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("value", priceCents / 100.0);
		// false (o padrão do Asaas, dito às claras): só as próximas cobranças mudam, a fatura aberta fica como está.
		body.put("updatePendingPayments", false);
		call("PUT", "/subscriptions/" + subscriptionId, body);
	}

	private static String id(JsonNode node) {
		JsonNode id = node.path("id");
		if (!id.isString() || id.asString().isBlank()) {
			throw BillingUnavailable.exception();
		}
		return id.asString();
	}

	private JsonNode call(String method, String path, Object body) {
		try {
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(baseUrl + path))
					.timeout(Duration.ofSeconds(10)).header("access_token", apiKey)
					.header("Content-Type", "application/json");
			request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
					: HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));
			HttpResponse<String> response = HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() / 100 != 2) {
				// Nunca registra o corpo da requisição (dados da pessoa) nem a chave.
				LOG.error("Asaas {} {} respondeu HTTP {}", method, path, response.statusCode());
				throw BillingUnavailable.exception();
			}
			return JSON.readTree(response.body());
		}
		catch (IOException | JacksonException e) {
			LOG.error("Asaas {} {} falhou: {}", method, path, e.getClass().getSimpleName());
			throw BillingUnavailable.exception();
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw BillingUnavailable.exception();
		}
	}
}
