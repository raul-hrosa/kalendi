package com.rhrosa.automation.appointments;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.auth.AuthInfo;
import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.IdPath;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import tools.jackson.databind.JsonNode;

@Tag(name = "appointments")
@RestController
@RequestMapping("/api/v1/appointments")
class AppointmentsController {

	private static final int MAX_REASON = 500;

	private final AppointmentsService appointments;

	AppointmentsController(AppointmentsService appointments) {
		this.appointments = appointments;
	}

	// Rotas fixas antes de "/{id}".

	@Operation(summary = "Horários livres no dia (spec 6)",
			description = "Grade do expediente sem os ocupados; no painel não há antecedência mínima.")
	@GetMapping("/availability")
	Map<String, Object> availability(@RequestParam(required = false) String serviceId,
			@RequestParam(required = false) String date) {
		FieldErrors errors = new FieldErrors();
		UUID service = uuid("serviceId", serviceId, errors);
		LocalDate day = localDate("date", date, errors);
		errors.throwIfAny();
		return appointments.availability(service, day);
	}

	@Operation(summary = "Dias com vaga, de hoje até o horizonte da agenda")
	@GetMapping("/available-dates")
	Map<String, Object> availableDates(@RequestParam(required = false) String serviceId) {
		FieldErrors errors = new FieldErrors();
		UUID service = uuid("serviceId", serviceId, errors);
		errors.throwIfAny();
		return appointments.availableDates(service);
	}

	@Operation(summary = "Lista por período e status",
			description = "from/to em data local (YYYY-MM-DD) ou ISO; status separado por vírgula.")
	@GetMapping
	Map<String, List<AppointmentView>> list(@RequestParam(required = false) String from,
			@RequestParam(required = false) String to, @RequestParam(required = false) String status,
			@RequestParam(required = false) String paid, @RequestParam(required = false) String limit) {
		return Map.of("items", appointments.list(AppointmentQuery.parse(from, to, status, paid, limit)));
	}

	@GetMapping("/{id}")
	AppointmentView detail(@PathVariable String id) {
		return appointments.detail(IdPath.parse(id));
	}

	@Operation(summary = "Criação manual (source ADMIN)",
			description = "Horário precisa estar na grade e no futuro (400). Conflito: 409 SLOT_UNAVAILABLE.")
	@PostMapping
	AppointmentView create(@Valid @RequestBody CreateAppointmentRequest body) {
		return appointments.create(body);
	}

	@Operation(summary = "Marca como realizado, não compareceu ou volta a confirmado; edita observações")
	@PatchMapping("/{id}")
	AppointmentView update(@PathVariable String id, @RequestBody JsonNode body) {
		return appointments.update(IdPath.parse(id), body);
	}

	@Operation(summary = "Remarca só esta sessão (as outras do atendimento recorrente não mudam)",
			description = "Horário indisponível: 409 SLOT_UNAVAILABLE. Cancelada ou realizada: 409 CONFLICT.")
	@PostMapping("/{id}/reschedule")
	AppointmentView reschedule(@PathVariable String id, @Valid @RequestBody RescheduleAppointmentRequest body) {
		return appointments.reschedule(IdPath.parse(id), body);
	}

	@Operation(summary = "Aprova um pedido do link público",
			description = "Só pedido pendente (senão 409). Sessão online aceita o link da reunião.")
	@PostMapping("/{id}/approve")
	AppointmentView approve(@PathVariable String id,
			@Valid @RequestBody(required = false) ApproveAppointmentRequest body, @AuthenticationPrincipal AuthInfo auth) {
		return appointments.approve(IdPath.parse(id), body == null ? null : body.meetUrl(), auth);
	}

	@Operation(summary = "Recusa um pedido do link público (libera o horário)",
			description = "Só pedido pendente (senão 409).")
	@PostMapping("/{id}/decline")
	AppointmentView decline(@PathVariable String id, @AuthenticationPrincipal AuthInfo auth) {
		return appointments.decline(IdPath.parse(id), auth);
	}

	@Operation(summary = "Cancela uma sessão confirmada", description = "Já cancelada: devolve a sessão sem mudar nada.")
	@PatchMapping("/{id}/cancel")
	AppointmentView cancel(@PathVariable String id, @RequestBody(required = false) JsonNode body,
			@AuthenticationPrincipal AuthInfo auth) {
		return appointments.cancel(IdPath.parse(id), reason(body), auth);
	}

	/** Motivo opcional, até 500 caracteres; vazio vira nulo. */
	private static String reason(JsonNode body) {
		JsonNode node = body == null || !body.isObject() ? null : body.get("reason");
		if (node == null) {
			return null;
		}
		FieldErrors errors = new FieldErrors();
		if (!node.isString()) {
			errors.add("reason", "Valor inválido");
		}
		else if (node.asString().trim().length() > MAX_REASON) {
			errors.add("reason", "Use no máximo " + MAX_REASON + " caracteres");
		}
		errors.throwIfAny();
		String text = node.asString().trim();
		return text.isEmpty() ? null : text;
	}

	private static UUID uuid(String path, String value, FieldErrors errors) {
		try {
			return UUID.fromString(value);
		}
		catch (IllegalArgumentException | NullPointerException e) {
			errors.add(path, "Identificador inválido");
			return null;
		}
	}

	private static LocalDate localDate(String path, String value, FieldErrors errors) {
		try {
			return LocalDate.parse(value);
		}
		catch (DateTimeParseException | NullPointerException e) {
			errors.add(path, "Use uma data no formato AAAA-MM-DD");
			return null;
		}
	}
}
