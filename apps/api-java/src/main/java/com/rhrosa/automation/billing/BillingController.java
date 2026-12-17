package com.rhrosa.automation.billing;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.AppException;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.FieldErrors;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

@Tag(name = "billing")
@RestController
@RequestMapping("/api/v1/billing")
class BillingController {

	private final BillingService billing;

	BillingController(BillingService billing) {
		this.billing = billing;
	}

	@Operation(summary = "Estado da assinatura: teste grátis, plano e modo somente leitura")
	@GetMapping
	BillingView get(@AuthenticationPrincipal AuthInfo auth) {
		return billing.get(auth.tenantId());
	}

	@Operation(summary = "Planos que podem ser contratados hoje, com os complementos que cada um aceita")
	@GetMapping("/plans")
	List<AvailablePlan> plans() {
		return billing.availablePlans();
	}

	@Operation(summary = "Abre a cobrança do plano escolhido",
			description = "Devolve a página de pagamento do provedor. Assinatura ativa: 409.")
	@PostMapping("/checkout")
	@ResponseStatus(HttpStatus.CREATED)
	Map<String, String> checkout(@RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo auth) {
		return Map.of("checkoutUrl",
				billing.checkout(auth.tenantId(), auth.name(), auth.email(), planKey(body), addonKeys(body)));
	}

	@Operation(summary = "Eventos de cobrança do Asaas",
			description = "Exige o cabeçalho asaas-access-token. Evento repetido ou desconhecido: 200 sem efeito.")
	@PostMapping("/webhook")
	Map<String, Boolean> webhook(@RequestHeader(value = "asaas-access-token", required = false) String token,
			@RequestBody(required = false) JsonNode payload) {
		// O token vem primeiro: quem não é o Asaas recebe 401 mesmo sem corpo.
		if (!billing.isValidWebhookToken(token)) {
			throw new AppException(ErrorCode.UNAUTHORIZED, "Token inválido", HttpStatus.UNAUTHORIZED, null);
		}
		JsonNode body = payload == null ? MissingNode.getInstance() : payload;
		billing.applyEvent(new BillingService.Event(text(body, "event"), subscriptionId(body),
				text(body.path("payment"), "dueDate")));
		return Map.of("ok", true);
	}

	@Operation(summary = "Troca o plano e os complementos de uma assinatura ativa",
			description = "Upgrade e complemento novo valem na hora; downgrade e remoção, no fim do período pago. "
					+ "O valor das próximas cobranças muda no provedor. Assinatura que não está ativa: 409.")
	@PutMapping("/subscription")
	BillingView change(@RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo auth, HttpServletRequest request) {
		return billing.change(auth.tenantId(), auth.userId(), request.getRemoteAddr(), planKey(body), addonKeys(body));
	}

	/** Lista de chaves de complementos: ausente vale lista vazia; cada item precisa ser um texto. */
	private static List<String> addonKeys(JsonNode body) {
		JsonNode node = body.path("addonKeys");
		if (node.isMissingNode() || node.isNull()) {
			return List.of();
		}
		FieldErrors errors = new FieldErrors();
		List<String> keys = new java.util.ArrayList<>();
		if (!node.isArray()) {
			errors.add("addonKeys", "Envie uma lista de complementos");
		}
		else {
			for (int i = 0; i < node.size(); i++) {
				if (node.get(i).isString()) {
					keys.add(node.get(i).asString());
				}
				else {
					errors.add("addonKeys[" + i + "]", "Complemento inválido");
				}
			}
		}
		errors.throwIfAny();
		return keys;
	}

	/** A chave só é conferida contra o catálogo no serviço; aqui basta ser um texto. */
	private static String planKey(JsonNode body) {
		JsonNode node = body.path("planKey");
		if (node.isString() && !node.asString().isBlank()) {
			return node.asString();
		}
		throw new FieldErrors().add("planKey", "Escolha um plano disponível").throwNow();
	}

	/** A assinatura vem em {@code payment.subscription} (cobranças) ou em {@code subscription.id} (cancelamento). */
	private static String subscriptionId(JsonNode body) {
		String fromPayment = text(body.path("payment"), "subscription");
		return fromPayment != null ? fromPayment : text(body.path("subscription"), "id");
	}

	private static String text(JsonNode node, String field) {
		JsonNode value = node.path(field);
		return value.isString() && !value.asString().isBlank() ? value.asString() : null;
	}
}
