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
import com.rhrosa.automation.common.web.QueryParams;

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
	private final PanelAppointments panel;

	AppointmentsController(AppointmentsService appointments, PanelAppointments panel) {
		this.appointments = appointments;
		this.panel = panel;
	}

	// Rotas fixas antes de "/{id}".

	@Operation(summary = "Horários livres no dia (spec 6)",
			description = "Grade do expediente sem os ocupados; no painel não há antecedência mínima.")
	@GetMapping("/availability")
	Map<String, Object> availability(@RequestParam(required = false) String serviceId,
			@RequestParam(required = false) String date) {
		FieldErrors errors = new FieldErrors();
		UUID service = QueryParams.uuid("serviceId", serviceId, errors);
		LocalDate day = QueryParams.localDate("date", date, errors);
		errors.throwIfAny();
		return appointments.availability(service, day);
	}

	@Operation(summary = "Dias com vaga, de hoje até o horizonte da agenda")
	@GetMapping("/available-dates")
	Map<String, Object> availableDates(@RequestParam(required = false) String serviceId) {
		FieldErrors errors = new FieldErrors();
		UUID service = QueryParams.uuid("serviceId", serviceId, errors);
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
		return panel.create(body);
	}

	@Operation(summary = "Marca como realizado, não compareceu ou volta a confirmado; edita observações, pagamento e valor")
	@PatchMapping("/{id}")
	AppointmentView update(@PathVariable String id, @RequestBody JsonNode body, @AuthenticationPrincipal AuthInfo auth) {
		return panel.update(IdPath.parse(id), body, auth);
	}

	@Operation(summary = "Remarca só esta sessão (as outras do atendimento recorrente não mudam)",
			description = "Horário indisponível: 409 SLOT_UNAVAILABLE. Cancelada ou realizada: 409 CONFLICT.")
	@PostMapping("/{id}/reschedule")
	AppointmentView reschedule(@PathVariable String id, @Valid @RequestBody RescheduleAppointmentRequest body) {
		return panel.reschedule(IdPath.parse(id), body);
	}

	@Operation(summary = "Aprova um pedido do link público",
			description = "Só pedido pendente (senão 409). Sessão online aceita o link da reunião.")
	@PostMapping("/{id}/approve")
	AppointmentView approve(@PathVariable String id,
			@Valid @RequestBody(required = false) ApproveAppointmentRequest body, @AuthenticationPrincipal AuthInfo auth) {
		return panel.approve(IdPath.parse(id), body == null ? null : body.meetUrl(), auth);
	}

	@Operation(summary = "Gera o link do Google Meet de uma sessão online confirmada",
			description = "Precisa da conta Google conectada (503 sem ela). Sessão que já tem link: 409.")
	@PostMapping("/{id}/meet")
	AppointmentView generateMeet(@PathVariable String id) {
		return panel.generateMeet(IdPath.parse(id));
	}

	@Operation(summary = "Recusa um pedido do link público (libera o horário)",
			description = "Só pedido pendente (senão 409).")
	@PostMapping("/{id}/decline")
	AppointmentView decline(@PathVariable String id, @AuthenticationPrincipal AuthInfo auth) {
		return panel.decline(IdPath.parse(id), auth);
	}

	@Operation(summary = "Cancela uma sessão confirmada", description = "Já cancelada: devolve a sessão sem mudar nada.")
	@PatchMapping("/{id}/cancel")
	AppointmentView cancel(@PathVariable String id, @RequestBody(required = false) JsonNode body,
			@AuthenticationPrincipal AuthInfo auth) {
		return panel.cancel(IdPath.parse(id), reason(body), auth);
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
}
