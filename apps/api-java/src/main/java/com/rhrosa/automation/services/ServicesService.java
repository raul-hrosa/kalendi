package com.rhrosa.automation.services;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.IdPath;

import tools.jackson.databind.JsonNode;

/** Serviços do módulo Agendamento (spec 7.5). */
@Service
public class ServicesService {

	private final ServiceRepository services;

	ServicesService(ServiceRepository services) {
		this.services = services;
	}

	@Transactional(readOnly = true)
	public List<ServiceView> list() {
		return services.findAllByOrderBySortOrderAscNameAsc().stream().map(ServiceView::of).toList();
	}

	@Transactional
	public ServiceView create(CreateServiceRequest body) {
		int sortOrder = body.sortOrder() != null ? body.sortOrder() : nextSortOrder();
		ServiceOffering row = services.saveAndFlush(new ServiceOffering(body.name(), body.description(),
				body.durationMinutes(), body.price(), body.active(), sortOrder));
		return ServiceView.of(row);
	}

	/** Atualização parcial: só os campos presentes no corpo mudam ({@code null} explícito limpa o campo). */
	@Transactional
	public ServiceView update(UUID id, JsonNode body) {
		FieldErrors errors = new FieldErrors();
		ServiceOffering row = services.findById(id).orElseThrow(() -> IdPath.notFound("Serviço"));
		if (!body.isObject() || body.isEmpty()) {
			throw errors.add("", "Informe ao menos um campo").throwNow();
		}
		if (body.has("name")) {
			String name = body.get("name").isString() ? body.get("name").asString().trim() : "";
			if (name.isEmpty()) {
				errors.add("name", "Informe o nome");
			} else if (name.length() > 24) {
				errors.add("name", "Use no máximo 24 caracteres");
			} else {
				row.setName(name);
			}
		}
		if (body.has("description")) {
			JsonNode node = body.get("description");
			String text = node.isNull() ? null : node.isString() ? node.asString().trim() : "\0";
			if ("\0".equals(text)) {
				errors.add("description", "Texto inválido");
			} else if (text != null && text.length() > 72) {
				errors.add("description", "Use no máximo 72 caracteres");
			} else {
				row.setDescription(ServiceFields.blankToNull(text));
			}
		}
		if (body.has("durationMinutes")) {
			JsonNode node = body.get("durationMinutes");
			if (!node.isIntegralNumber() || node.asInt() < 5 || node.asInt() > 480) {
				errors.add("durationMinutes", "Use de 5 a 480 minutos");
			} else {
				row.setDurationMinutes(node.asInt());
			}
		}
		if (body.has("price")) {
			JsonNode node = body.get("price");
			if (node.isNull()) {
				row.setPrice(null);
			} else if (!node.isNumber() || node.decimalValue().signum() < 0
					|| node.decimalValue().compareTo(new BigDecimal("99999999")) > 0) {
				errors.add("price", "Valor inválido");
			} else {
				row.setPrice(node.decimalValue().setScale(2, RoundingMode.HALF_UP));
			}
		}
		if (body.has("active")) {
			if (body.get("active").isBoolean()) {
				row.setActive(body.get("active").asBoolean());
			} else {
				errors.add("active", "Valor inválido");
			}
		}
		if (body.has("sortOrder")) {
			JsonNode node = body.get("sortOrder");
			if (!node.isIntegralNumber() || node.asInt() < 0 || node.asInt() > 10_000) {
				errors.add("sortOrder", "Use de 0 a 10000");
			} else {
				row.setSortOrder(node.asInt());
			}
		}
		errors.throwIfAny();
		return ServiceView.of(services.saveAndFlush(row));
	}

	private int nextSortOrder() {
		Integer max = services.maxSortOrder();
		return max == null ? 0 : max + 1;
	}
}
