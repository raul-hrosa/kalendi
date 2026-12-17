package com.rhrosa.automation.publicapi;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.rhrosa.automation.common.error.FieldErrors;
import com.rhrosa.automation.common.web.QueryParams;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;

/** Link público do psicólogo: sem login. O paciente só vê horários livres, nunca outros pacientes. */
@Tag(name = "public")
@RestController
@RequestMapping("/api/v1/public/psychologists/{slug}")
class PublicController {

	private final PublicBookingService booking;
	private final PatientAccessService patientAccess;

	PublicController(PublicBookingService booking, PatientAccessService patientAccess) {
		this.booking = booking;
		this.patientAccess = patientAccess;
	}

	@Operation(summary = "Nome, serviços e janela de agendamento do psicólogo")
	@GetMapping
	Map<String, Object> profile(@PathVariable String slug) {
		return booking.profile(slug);
	}

	@Operation(summary = "Dias com horário livre (antecedência mínima e janela da empresa)")
	@GetMapping("/available-dates")
	Map<String, Object> availableDates(@PathVariable String slug, @RequestParam(required = false) String serviceId) {
		FieldErrors errors = new FieldErrors();
		UUID service = QueryParams.uuid("serviceId", serviceId, errors);
		errors.throwIfAny();
		return booking.availableDates(slug, service);
	}

	@Operation(summary = "Horários livres no dia")
	@GetMapping("/availability")
	Map<String, Object> availability(@PathVariable String slug, @RequestParam(required = false) String serviceId,
			@RequestParam(required = false) String date) {
		FieldErrors errors = new FieldErrors();
		UUID service = QueryParams.uuid("serviceId", serviceId, errors);
		LocalDate day = QueryParams.localDate("date", date, errors);
		errors.throwIfAny();
		return booking.availability(slug, service, day);
	}

	@Operation(summary = "Pede uma sessão",
			description = "Cria um pedido pendente que reserva o horário até o psicólogo responder.")
	@PostMapping("/requests")
	@ResponseStatus(HttpStatus.ACCEPTED)
	Map<String, Boolean> request(@PathVariable String slug, @Valid @RequestBody PublicBookingRequest body,
			HttpServletRequest http) {
		return booking.request(slug, body, http.getRemoteAddr());
	}

	@Operation(summary = "Pede o link de acesso da área do paciente",
			description = "A resposta é a mesma exista ou não um paciente com esse e-mail.")
	@PostMapping("/access")
	@ResponseStatus(HttpStatus.ACCEPTED)
	Map<String, Boolean> access(@PathVariable String slug, @Valid @RequestBody PublicAccessRequest body,
			HttpServletRequest http) {
		return patientAccess.requestLink(slug, body.email(), http.getRemoteAddr());
	}
}
