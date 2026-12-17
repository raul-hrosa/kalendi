package com.rhrosa.automation.billing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.support.AsaasStub;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class AsaasGatewayTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final String UNAVAILABLE = "A cobrança não está disponível agora. Tente de novo em alguns minutos.";

	@BeforeEach
	void clean() {
		AsaasStub.reset();
	}

	private static AsaasGateway gateway() {
		return new AsaasGateway("chave-secreta", AsaasStub.url());
	}

	private static BillingGateway.NewSubscription input(String planName, int priceCents, UUID tenant) {
		return new BillingGateway.NewSubscription("Helena", "h@exemplo.com", planName, priceCents, tenant);
	}

	@Test
	void createsTheCustomerAndAMonthlySubscriptionWithThePlanPriceAndReturnsTheCheckoutPage() throws Exception {
		UUID tenant = UUID.randomUUID();
		var created = gateway().createSubscription(input("Completo", 4990, tenant));
		assertThat(created.customerId()).startsWith("cus_");
		assertThat(created.subscriptionId()).startsWith("sub_");
		assertThat(created.checkoutUrl()).startsWith("https://asaas.test/i/");

		var customer = AsaasStub.calls("POST", "/customers").get(0);
		assertThat(customer.accessToken()).isEqualTo("chave-secreta");
		JsonNode c = JSON.readTree(customer.body());
		assertThat(c.get("name").asString()).isEqualTo("Helena");
		assertThat(c.get("email").asString()).isEqualTo("h@exemplo.com");
		assertThat(c.get("externalReference").asString()).isEqualTo(tenant.toString());

		JsonNode s = JSON.readTree(AsaasStub.calls("POST", "/subscriptions").get(0).body());
		assertThat(s.get("customer").asString()).isEqualTo(created.customerId());
		assertThat(s.get("cycle").asString()).isEqualTo("MONTHLY");
		assertThat(s.get("billingType").asString()).isEqualTo("UNDEFINED");
		assertThat(s.get("value").asDouble()).isEqualTo(49.9);
		assertThat(s.get("description").asString()).isEqualTo("Agenda Psi — plano Completo");
		assertThat(s.get("nextDueDate").asString()).isEqualTo(LocalDate.now(ZoneOffset.UTC).toString());
		assertThat(s.get("externalReference").asString()).isEqualTo(tenant.toString());
		assertThat(AsaasStub.calls("GET", "/subscriptions/" + created.subscriptionId() + "/payments")).hasSize(1);
	}

	@Test
	void theBasicPlanCosts1990() throws Exception {
		gateway().createSubscription(input("Básico", 1990, UUID.randomUUID()));
		assertThat(JSON.readTree(AsaasStub.calls("POST", "/subscriptions").get(0).body()).get("value").asDouble()).isEqualTo(19.9);
	}

	@Test
	void aProviderErrorBecomes503WithoutLeakingTheKey() {
		AsaasStub.script("POST", "/customers", 400, "{\"errors\":[]}");
		assertThatThrownBy(() -> gateway().createSubscription(input("Básico", 1990, UUID.randomUUID())))
				.isInstanceOfSatisfying(AppException.class, e -> {
					assertThat(e.status().value()).isEqualTo(503);
					assertThat(e.getMessage()).isEqualTo(UNAVAILABLE).doesNotContain("chave-secreta");
				});
	}

	@Test
	void aSubscriptionWithoutAnInvoiceUrlIs503() {
		AsaasStub.script("GET", "/subscriptions/", 200, "{\"data\":[]}");
		assertThatThrownBy(() -> gateway().createSubscription(input("Básico", 1990, UUID.randomUUID())))
				.isInstanceOfSatisfying(AppException.class, e -> assertThat(e.status().value()).isEqualTo(503));
	}

	@Test
	void anUnreachableProviderIs503() {
		var down = new AsaasGateway("chave-secreta", "http://127.0.0.1:1/v3");
		assertThatThrownBy(() -> down.createSubscription(input("Básico", 1990, UUID.randomUUID())))
				.isInstanceOfSatisfying(AppException.class, e -> assertThat(e.status().value()).isEqualTo(503));
	}

	@Test
	void cancelDeletesTheSubscription() {
		gateway().cancel("sub_9");
		assertThat(AsaasStub.calls("DELETE", "/subscriptions/sub_9")).hasSize(1);
	}

	@Test
	void withoutAKeyThePaymentIsUnavailable() {
		var none = new UnconfiguredBillingGateway();
		assertThatThrownBy(() -> none.createSubscription(input("Básico", 1990, UUID.randomUUID()))).isInstanceOf(AppException.class)
				.hasMessage(UNAVAILABLE);
		assertThatThrownBy(() -> none.cancel("sub_1")).isInstanceOf(AppException.class);
	}
}
